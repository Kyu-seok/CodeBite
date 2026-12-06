package com.codebite.problem.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Every problem's Recall Set (GLOSSARY.md, ADR 0016), read once from {@code recall-sets/<slug>.json}
 * on the classpath and keyed by the Slug it is filed under. A file that doesn't parse fails startup
 * rather than a request. What a well-formed one holds is {@code RecallSetsAreWellFormedTest}'s.
 */
@Component
public class RecallSets {

    private static final Logger log = LoggerFactory.getLogger(RecallSets.class);
    private static final String DIRECTORY = "recall-sets/";
    private static final String SUFFIX = ".json";

    private final Map<String, JsonNode> bySlug = new HashMap<>();

    public RecallSets() {
        this("classpath:");
    }

    /** Reads from {@code root} instead of the classpath root, e.g. {@code classpath:fixtures/}. */
    public RecallSets(String root) {
        ObjectMapper json = new ObjectMapper();
        for (Resource resource : find(root + DIRECTORY + "*" + SUFFIX)) {
            String filename = resource.getFilename();
            if (filename == null) continue;
            try {
                bySlug.put(filename.substring(0, filename.length() - SUFFIX.length()), json.readTree(read(resource)));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Recall Set is not valid JSON: " + DIRECTORY + filename
                        + ": " + e.getOriginalMessage(), e);
            }
        }
        log.info("Loaded {} recall sets", bySlug.size());
    }

    public boolean has(String slug) {
        return bySlug.containsKey(slug);
    }

    /** The Recall Set filed under {@code slug}, as a copy of its JSON. */
    public Optional<JsonNode> of(String slug) {
        return Optional.ofNullable(bySlug.get(slug)).map(JsonNode::deepCopy);
    }

    /** Every Slug a Recall Set is filed under, in order. */
    public Set<String> slugs() {
        return new TreeSet<>(bySlug.keySet());
    }

    private static Resource[] find(String pattern) {
        try {
            return new PathMatchingResourcePatternResolver().getResources(pattern);
        } catch (FileNotFoundException e) {
            return new Resource[0]; // no recall-sets/ directory: no Recall Sets
        } catch (IOException e) {
            throw new UncheckedIOException("Could not list " + pattern, e);
        }
    }

    private static String read(Resource resource) {
        try (InputStream is = resource.getInputStream()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + DIRECTORY + resource.getFilename(), e);
        }
    }
}
