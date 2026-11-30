package com.codebite.solution.service;

import com.codebite.problem.entity.Tag;
import com.codebite.solution.entity.Solution;
import jakarta.persistence.criteria.Join;
import org.springframework.data.jpa.domain.Specification;

import java.util.Locale;

public final class SolutionSpecifications {

    private SolutionSpecifications() {
    }

    public static Specification<Solution> publishedForProblem(Long problemId) {
        return (root, query, cb) -> cb.and(
                cb.isTrue(root.get("published")),
                cb.equal(root.get("problem").get("id"), problemId)
        );
    }

    /**
     * Solutions listing the code {@code language} in any case: requests take any case of a code, as
     * {@link com.codebite.judge.Language#fromCode} does, and rows stored before codes were
     * lower-cased on the way in may hold a mixed-case one.
     */
    public static Specification<Solution> hasLanguage(String language) {
        return (root, query, cb) -> {
            Join<Solution, String> languages = root.join("languages");
            query.distinct(true);
            return cb.equal(cb.lower(languages), language.toLowerCase(Locale.ROOT));
        };
    }

    public static Specification<Solution> hasTagSlug(String tagSlug) {
        return (root, query, cb) -> {
            Join<Solution, Tag> tags = root.join("tags");
            query.distinct(true);
            return cb.equal(tags.get("slug"), tagSlug);
        };
    }

    public static Specification<Solution> titleContains(String search) {
        return (root, query, cb) ->
                cb.like(cb.lower(root.get("title")), "%" + search.toLowerCase() + "%");
    }
}
