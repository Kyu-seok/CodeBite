package com.codebite.recommendation.service;

import com.codebite.problem.entity.Problem;
import com.codebite.progress.UserProgress;
import com.codebite.recommendation.dto.RoadmapNextItem;
import com.codebite.recommendation.dto.RoadmapNextProblem;
import com.codebite.recommendation.dto.WeakCategoryItem;
import com.codebite.review.dto.TagConfidenceItem;
import com.codebite.review.repository.ReviewRepository;
import com.codebite.roadmap.entity.RoadmapCategory;
import com.codebite.roadmap.repository.RoadmapCategoryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class RecommendationService {

    private final ReviewRepository reviewRepository;
    private final RoadmapCategoryRepository roadmapRepository;
    private final UserProgress userProgress;

    public RecommendationService(ReviewRepository reviewRepository,
                                 RoadmapCategoryRepository roadmapRepository,
                                 UserProgress userProgress) {
        this.reviewRepository = reviewRepository;
        this.roadmapRepository = roadmapRepository;
        this.userProgress = userProgress;
    }

    /**
     * Tags ranked ascending by average rating (lowest = weakest).
     * Maps confidence to numeric: AGAIN=1, HARD=2, GOOD=3, EASY=4.
     */
    @Transactional(readOnly = true)
    public List<WeakCategoryItem> getWeakTags(Long userId, int limit) {
        return TagConfidenceItem.pivot(reviewRepository.countConfidenceByTag(userId)).stream()
                .map(item -> new WeakCategoryItem(
                        item.tagSlug(), item.tagName(), item.averageConfidence(), item.total()))
                .sorted((a, b) -> Double.compare(a.avgConfidence(), b.avgConfidence()))
                .limit(Math.max(1, limit))
                .toList();
    }

    /**
     * Roadmap categories whose prerequisites are all "fully solved" by the user
     * but which themselves still have unsolved offered problems (published, never the Tutorial Problem).
     */
    @Transactional(readOnly = true)
    public List<RoadmapNextItem> getRoadmapNext(Long userId) {
        List<RoadmapCategory> categories = roadmapRepository.findAllByOrderByDisplayOrderAsc();
        Set<Long> solvedProblemIds = userProgress.solvedProblemIds(userId);

        // Determine which categories are fully solved (every offered problem solved).
        Map<Long, Boolean> isCategorySolved = new HashMap<>();
        for (RoadmapCategory cat : categories) {
            List<Problem> offered = cat.offeredProblems();
            boolean allSolved = offered.stream().allMatch(p -> solvedProblemIds.contains(p.getId()));
            // Treat a category with nothing offered as not-solved (nothing to suggest, skip below).
            isCategorySolved.put(cat.getId(), !offered.isEmpty() && allSolved);
        }

        return categories.stream()
                .filter(cat -> {
                    boolean prereqsCleared = cat.getPrerequisites().stream()
                            .allMatch(p -> isCategorySolved.getOrDefault(p.getId(), false));
                    boolean selfNotDone = !isCategorySolved.get(cat.getId());
                    boolean hasUnsolvedPublished = cat.offeredProblems().stream()
                            .anyMatch(p -> !solvedProblemIds.contains(p.getId()));
                    return prereqsCleared && selfNotDone && hasUnsolvedPublished;
                })
                .map(cat -> new RoadmapNextItem(
                        cat.getSlug(),
                        cat.getName(),
                        cat.getDescription(),
                        cat.offeredProblems().stream()
                                .filter(p -> !solvedProblemIds.contains(p.getId()))
                                .limit(3)
                                .map(p -> new RoadmapNextProblem(
                                        p.getSlug(), p.getTitle(), p.getDifficulty()))
                                .toList()
                ))
                .toList();
    }
}
