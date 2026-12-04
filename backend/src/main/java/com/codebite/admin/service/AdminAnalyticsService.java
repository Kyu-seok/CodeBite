package com.codebite.admin.service;

import com.codebite.admin.dto.AdminRecentSubmission;
import com.codebite.admin.dto.AdminUserDto;
import com.codebite.admin.dto.DailySubmissionDto;
import com.codebite.admin.dto.OnboardingSuccess;
import com.codebite.admin.dto.OverviewStats;
import com.codebite.admin.dto.ProblemAnalyticsDto;
import com.codebite.problem.entity.Difficulty;
import com.codebite.problem.entity.Problem;
import com.codebite.problem.repository.ProblemRepository;
import com.codebite.progress.ProblemPopularity;
import com.codebite.progress.ProblemPopularity.Rate;
import com.codebite.progress.UserProgress;
import com.codebite.progress.UserProgress.SignUp;
import com.codebite.submission.entity.Submission;
import com.codebite.submission.repository.SubmissionRepository;
import com.codebite.user.repository.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

@Service
public class AdminAnalyticsService {

    /** How soon after signing up a first Accepted counts as onboarding having worked. */
    private static final Duration ONBOARDING_WINDOW = Duration.ofHours(24);

    private final UserRepository userRepository;
    private final ProblemRepository problemRepository;
    private final SubmissionRepository submissionRepository;
    private final ProblemPopularity problemPopularity;
    private final UserProgress userProgress;
    private final Clock clock;

    public AdminAnalyticsService(UserRepository userRepository,
                                  ProblemRepository problemRepository,
                                  SubmissionRepository submissionRepository,
                                  ProblemPopularity problemPopularity,
                                  UserProgress userProgress,
                                  Clock clock) {
        this.userRepository = userRepository;
        this.problemRepository = problemRepository;
        this.submissionRepository = submissionRepository;
        this.problemPopularity = problemPopularity;
        this.userProgress = userProgress;
        this.clock = clock;
    }

    /** Today as a UTC day (docs/adr/0001), whatever zone the clock carries. */
    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    @Transactional(readOnly = true)
    public OverviewStats getOverviewStats() {
        long totalUsers = userRepository.count();
        long totalProblems = problemRepository.count();
        long totalSubmissions = submissionRepository.count();

        Instant startOfToday = today().atStartOfDay(ZoneOffset.UTC).toInstant();
        long submissionsToday = submissionRepository.countSince(startOfToday);

        return new OverviewStats(totalUsers, totalProblems, totalSubmissions, submissionsToday);
    }

    @Transactional(readOnly = true)
    public List<DailySubmissionDto> getDailySubmissions(int days) {
        Instant since = today().minusDays(days).atStartOfDay(ZoneOffset.UTC).toInstant();
        return submissionRepository.countDailySubmissions(since).stream()
                .map(day -> new DailySubmissionDto(day.day(), day.count()))
                .toList();
    }

    @Transactional(readOnly = true)
    public OnboardingSuccess getOnboardingSuccess(int days) {
        Instant since = today().minusDays(days).atStartOfDay(ZoneOffset.UTC).toInstant();
        List<SignUp> signUps = userProgress.signUpsSince(since);
        long accepted = signUps.stream()
                .filter(s -> s.firstAcceptedAt() != null
                        && !s.firstAcceptedAt().isAfter(s.signedUpAt().plus(ONBOARDING_WINDOW)))
                .count();
        Double percent = signUps.isEmpty() ? null
                : Math.round(accepted * 1000.0 / signUps.size()) / 10.0;
        return new OnboardingSuccess(days, signUps.size(), accepted, percent);
    }

    @Transactional(readOnly = true)
    public List<ProblemAnalyticsDto> getProblemAnalytics() {
        Map<Long, Rate> rates = problemPopularity.acceptanceRatesForAll();
        return problemRepository.findAll().stream()
                .map(p -> {
                    Rate rate = rates.getOrDefault(p.getId(), Rate.NONE);
                    return new ProblemAnalyticsDto(
                            p.getId(), p.getTitle(), p.getSlug(), p.getDifficulty(),
                            rate.total(), rate.accepted(), rate.percent()
                    );
                })
                .sorted((a, b) -> Long.compare(b.totalSubmissions(), a.totalSubmissions()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AdminRecentSubmission> getRecentSubmissions(int limit) {
        return submissionRepository.findRecentGlobal(PageRequest.of(0, limit)).stream()
                .map(s -> new AdminRecentSubmission(
                        s.getId(),
                        s.getUser().getUsername(),
                        s.getProblem().getTitle(),
                        s.getProblem().getSlug(),
                        s.getStatus(),
                        s.getLanguage(),
                        s.getRuntimeMs(),
                        s.getCreatedAt()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<AdminUserDto> getUsers(Pageable pageable) {
        return userRepository.findAllOverviews(pageable)
                .map(u -> new AdminUserDto(u.id(), u.username(), u.email(), u.role(), u.avatarUrl(),
                        u.createdAt(), u.solvedCount(), u.lastSubmittedAt()));
    }
}
