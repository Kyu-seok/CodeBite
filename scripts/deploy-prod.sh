#!/usr/bin/env bash
# Rolls production to the checked-out commit; Deploy (.github/workflows/deploy.yml) runs it on the
# server over SSH right after `git pull`:
#
#   scripts/deploy-prod.sh <previous-commit> <github-event>
#
# <previous-commit> is what the checkout held before the pull, the rollback target; <github-event>
# is push or workflow_dispatch (a manual run always rolls the backend, to pick up infra/.env).
# Builds the images, starts three new backend replicas beside the three old ones, drains the old
# ones once the new answer /api/health, then publishes the frontend build under the running nginx
# and updates the other services (docs/adr/0014). Goes back to <previous-commit> when nginx.conf
# fails its test (nothing was changed yet), when the new replicas never answer (they are removed,
# the old ones kept), and when the frontend publish fails or the final check stays unhealthy: by
# then the backend has rolled, so roll_back brings up the previous backend and publishes the
# previous frontend build. A change to infra/prometheus/ reloads Prometheus once the services are
# up, and a rollback reloads it onto the previous commit's config.
#
# Everything runs inside main(): a rollback checks out an older copy of this very file, and bash
# reads a script as it goes, but a function is read whole before it runs.
# DEPLOY_PROD_LIB=1 only defines the functions, for scripts/deploy-prod.test.sh.
set -euo pipefail

COMPOSE=(docker compose -f infra/docker-compose.prod.yml)

# No default provenance attestation on any build this script starts. BuildKit attaches one to every
# build, new each time, and under Docker's containerd image store an image's id is the digest of
# the index holding both: a fully cached build got a new id, so needs_roll rolled unchanged code
# and `up` recreated an unchanged nginx and worker (#403). `provenance: false` in the compose file
# doesn't do it: compose 5.1.0 leaves a false out of what it hands buildx.
export BUILDX_NO_DEFAULT_ATTESTATIONS=1

# Roll the backend only when its image or its compose config changed: a docs- or frontend-only
# merge builds from cache, and rolling identical replicas spends ~2 min for nothing.
# needs_roll <event> <new-image-id> <new-config-hash> [<old container id>...]
needs_roll() {
  local event=$1 image=$2 hash=$3; shift 3
  [[ $event == workflow_dispatch ]] && return 0
  (( $# )) || return 0
  local id old
  for id in "$@"; do
    old=$(docker inspect -f '{{.Image}} {{index .Config.Labels "com.docker.compose.config-hash"}}' "$id" 2>/dev/null) || old=""
    if [[ $old != "$image $hash" ]]; then
      # Which of the two differs, so a roll of unchanged code can be traced to its cause.
      echo "--- Rolling: replica $id has image/config '$old', the build has '$image $hash' ---"
      return 0
    fi
  done
  return 1
}

# Asks each container's /api/health itself, not through nginx (which may be down or point at
# stale DNS) and not Docker's healthcheck (which only looks every 15s).
# wait_healthy <attempts> <seconds between> <container id>...
wait_healthy() {
  local attempts=$1 pause=$2 i id all; shift 2
  for (( i = 1; i <= attempts; i++ )); do
    all=true
    for id in "$@"; do
      docker exec "$id" wget --quiet --tries=1 -O /dev/null http://localhost:8080/api/health 2>/dev/null \
        || { all=false; break; }
    done
    if [[ $all == true ]]; then
      echo "--- New replicas healthy after ~$(( (i - 1) * pause ))s ---"
      return 0
    fi
    sleep "$pause"
  done
  return 1
}

# `nginx -t` on the checked-out infra/nginx/ in a throwaway container of the nginx service: its
# image, its mounts and the compose network, where the config's fixed upstream names resolve.
# --name because `run` would otherwise take the service's container_name, which is in use.
# With no nginx running (a first bring-up) there is nothing serving to protect and no grafana yet
# for the config to resolve, so the config is first tested when nginx starts.
# Only a `ps` that answered with nothing skips the test: one that failed says nothing about nginx.
check_nginx_conf() {
  local running
  running=$("${COMPOSE[@]}" ps -q nginx) \
    || { echo "--- Could not ask compose whether nginx is running: config not tested ---"; return 1; }
  [[ -n $running ]] || { echo "--- No nginx running: not tested ---"; return 0; }
  "${COMPOSE[@]}" run --rm --no-deps --name codebite-nginx-conftest nginx nginx -t
}

# The one way a deploy reloads the running nginx.
reload_nginx() {
  "${COMPOSE[@]}" exec -T nginx nginx -s reload
}

# Prometheus reads its config file once, at start: a SIGHUP makes it read the checked-out
# infra/prometheus/ again (the compose file mounts the directory, so the container sees what git
# put there). A config it rejects leaves it on the one it had, and its log says why.
reload_prometheus() {
  "${COMPOSE[@]}" kill -s SIGHUP prometheus
}

# Publishes the built frontend into the volume nginx serves (frontend/publish.sh: assets first,
# index.html last) and sets front_published to yes or no. Fails when the publish does, with nginx
# still serving the previous build; main then rolls back.
publish_front() {
  local out
  echo "--- Publishing the frontend build ---"
  out=$("${COMPOSE[@]}" run --rm frontend) || {
    echo "$out"
    echo "--- FRONTEND PUBLISH FAILED: nginx still serves the previous build ---"
    return 1
  }
  echo "$out"
  front_published=no
  [[ $out != *"Frontend published"* ]] || front_published=yes
}

# After the publish: brings every other service up to date and leaves nginx running: a reload
# when something it serves or proxies changed, nothing otherwise. Only a change to the nginx
# service itself (its image, its compose definition) replaces the container, about 2 s with no
# listener on port 80, and the log says which of the three it was.
# update_front [<reason to reload>...]
update_front() {
  local why="" reason nginx_before all_before
  for reason in "$@"; do why="$why, $reason"; done
  nginx_before=$("${COMPOSE[@]}" ps -q nginx)

  all_before=$("${COMPOSE[@]}" ps -q | sort)
  "${COMPOSE[@]}" up -d --remove-orphans
  # A replaced container has a new address, and nginx resolved grafana's when it loaded its config.
  [[ $("${COMPOSE[@]}" ps -q | sort) == "$all_before" ]] || why="$why, containers replaced"

  if [[ -z $nginx_before ]]; then
    echo "--- nginx: started ---"
  elif [[ $("${COMPOSE[@]}" ps -q nginx) != "$nginx_before" ]]; then
    echo "--- nginx: recreated (its image or service definition changed) ---"
  elif [[ -n $why ]]; then
    reload_nginx
    echo "--- nginx: kept running, reloaded (${why#, }) ---"
  else
    echo "--- nginx: kept running, no reload (nothing it serves or proxies changed) ---"
  fi
}

# After `git checkout <previous-commit>`: the previous build back under nginx, whole (the same
# publish, so index.html is swapped last and both builds' assets stay). A previous commit from
# before the frontend had a service of its own bakes the files into nginx instead, and the
# `up --build` that follows restores that. Its caller tests its status, so errexit is off in here:
# each step is checked, and a failed one stops the restore (never a publish from a stale image).
restore_front() {
  local services
  services=$("${COMPOSE[@]}" --profile publish config --services) \
    || { echo "--- Restore: could not list the previous commit's services ---"; return 1; }
  grep -qx frontend <<<"$services" || return 0
  "${COMPOSE[@]}" --profile publish build frontend \
    || { echo "--- Restore: could not build the previous frontend image ---"; return 1; }
  "${COMPOSE[@]}" run --rm frontend \
    || { echo "--- Restore: could not publish the previous frontend build ---"; return 1; }
}

# The rollback once the backend has rolled: the previous commit's backend and other services, and
# its frontend build under nginx. Ends the deploy as failed.
# roll_back <previous-commit> <what failed>
roll_back() {
  local prev=$1
  echo "--- $2 — Rolling back to $prev ---"
  git checkout "$prev"
  restore_front \
    || echo "--- WARNING: PREVIOUS FRONTEND BUILD NOT RESTORED (above): nginx serves whatever build was last published, which may be the new one over the previous backend ---"
  "${COMPOSE[@]}" up -d --build --remove-orphans
  reload_nginx || true
  # The previous commit's scrape config, which may name another backend port.
  reload_prometheus || echo "--- WARNING: Prometheus not reloaded: it may scrape the rolled-back backend at the wrong port ---"
  echo "--- Rollback complete, waiting for recovery ---"
  sleep 30
  if curl -sf http://localhost/api/health >/dev/null 2>&1; then
    echo "--- Rollback healthy ---"
  else
    echo "--- WARNING: Rollback also unhealthy ---"
  fi
  exit 1
}

main() {
  local prev=$1 event=$2 reload=()
  echo "--- Previous commit: $prev ---"
  # Recorded so a log answers which Docker features the server has.
  echo "--- Docker $(docker version --format '{{.Server.Version}}'), $(docker compose version --short 2>/dev/null || docker compose version) ---"

  echo "--- Building new images ---"
  # The frontend image is behind a profile so `up` never starts it; it only runs to publish.
  "${COMPOSE[@]}" --profile publish build

  # Before anything is rolled, published or reloaded: a config nginx rejects stops the deploy here,
  # with nginx still serving under the one it loaded.
  echo "--- Testing infra/nginx/nginx.conf ---"
  if ! check_nginx_conf; then
    echo "--- NGINX CONFIG TEST FAILED — nothing was changed; back to $prev ---"
    git checkout "$prev"
    exit 1
  fi
  git diff --quiet "$prev" HEAD -- infra/nginx || reload+=("nginx.conf changed")

  local old_ids new_ids="" all_ids id
  old_ids=$("${COMPOSE[@]}" ps -q backend | tr '\n' ' ')
  echo "--- Old backend containers: $old_ids ---"

  local image hash
  image=$(docker image inspect -f '{{.Id}}' codebite-backend)
  hash=$("${COMPOSE[@]}" config --hash backend | awk '$1 == "backend" {print $2}')
  # shellcheck disable=SC2086 # old_ids is a list of ids
  if needs_roll "$event" "$image" "$hash" $old_ids; then
    echo "--- Starting new replicas alongside old ones ---"
    "${COMPOSE[@]}" up -d --no-deps --scale backend=6 --no-recreate backend

    all_ids=$("${COMPOSE[@]}" ps -q backend | tr '\n' ' ')
    for id in $all_ids; do
      case " $old_ids " in
        *" $id "*) ;;
        *) new_ids="$new_ids $id" ;;
      esac
    done
    echo "--- New backend containers:$new_ids ---"

    # Budget ~5 min: Spring Boot cold start on the mini PC is ~30-100s depending on JVM warm-up
    # and disk cache.
    echo "--- Waiting for new replicas to be healthy ---"
    # shellcheck disable=SC2086 # new_ids is a list of ids
    if ! wait_healthy 150 2 $new_ids; then
      # Remove only the new containers by id (no --remove-orphans, which can take nginx down) and
      # leave the old healthy replicas serving.
      echo "--- NEW REPLICAS NEVER HEALTHY — Rolling back to $prev ---"
      for id in $new_ids; do
        echo "--- Removing unhealthy new container $id ---"
        docker stop --time 15 "$id" 2>/dev/null || true
        docker rm -f "$id" 2>/dev/null || true
      done
      git checkout "$prev"
      "${COMPOSE[@]}" up -d --no-deps --scale backend=3 backend
      reload_nginx 2>/dev/null || true
      exit 1
    fi

    # Drain the old containers one by one (graceful shutdown).
    for id in $old_ids; do
      echo "--- Stopping old container $id ---"
      docker stop --time 30 "$id"
      docker rm "$id" 2>/dev/null || true
      sleep 5
    done
    reload+=("backend rolled")
  else
    echo "--- Backend image and config unchanged: keeping the running replicas ---"
  fi

  # Back to 3 replicas, then the frontend and every other service.
  "${COMPOSE[@]}" up -d --no-deps --scale backend=3 backend
  local front_published
  if ! publish_front; then
    roll_back "$prev" "FRONTEND PUBLISH FAILED"
  fi
  [[ $front_published == no ]] || reload+=("frontend published")
  update_front ${reload[@]+"${reload[@]}"}
  # After `up`, so a Prometheus that `up` recreated is only reloaded again, harmlessly. A failed
  # reload leaves the site serving, so it doesn't fail the deploy, but says so.
  if ! git diff --quiet "$prev" HEAD -- infra/prometheus; then
    if reload_prometheus; then
      echo "--- Prometheus: reloaded (infra/prometheus changed) ---"
    else
      echo "--- WARNING: Prometheus NOT reloaded: it scrapes with its old config until restarted ---"
    fi
  fi

  echo "--- Final health check ---"
  local healthy=false i
  for (( i = 1; i <= 24; i++ )); do
    sleep 5
    if curl -sf http://localhost/api/health >/dev/null 2>&1; then
      healthy=true
      echo "--- Deploy healthy (attempt $i) ---"
      break
    fi
    echo "--- Health check attempt $i failed, retrying... ---"
  done

  if [[ $healthy == false ]]; then
    roll_back "$prev" "HEALTH CHECK FAILED"
  fi

  docker image prune -f
  echo "--- Post-deploy status ---"
  "${COMPOSE[@]}" ps
}

if [[ -z ${DEPLOY_PROD_LIB:-} ]]; then
  [[ $# -eq 2 ]] || { echo "usage: scripts/deploy-prod.sh <previous-commit> <github-event>" >&2; exit 2; }
  main "$@"
fi
