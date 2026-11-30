package com.codebite.solution.service;

import com.codebite.common.exception.ResourceNotFoundException;
import com.codebite.judge.Language;
import com.codebite.problem.entity.Problem;
import com.codebite.problem.entity.Tag;
import com.codebite.problem.repository.ProblemRepository;
import com.codebite.problem.repository.TagRepository;
import com.codebite.solution.dto.CreateSolutionRequest;
import com.codebite.solution.dto.SolutionDetail;
import com.codebite.solution.dto.SolutionListItem;
import com.codebite.solution.dto.SortField;
import com.codebite.solution.dto.UpdateSolutionRequest;
import com.codebite.solution.entity.Solution;
import com.codebite.solution.entity.SolutionVote;
import com.codebite.solution.entity.VoteDirection;
import com.codebite.solution.repository.SolutionRepository;
import com.codebite.solution.repository.SolutionVoteRepository;
import com.codebite.submission.entity.Submission;
import com.codebite.submission.repository.SubmissionRepository;
import com.codebite.user.entity.User;
import com.codebite.user.repository.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.Set;

@Service
public class SolutionService {

    private final SolutionRepository solutionRepository;
    private final SolutionVoteRepository voteRepository;
    private final ProblemRepository problemRepository;
    private final TagRepository tagRepository;
    private final UserRepository userRepository;
    private final SubmissionRepository submissionRepository;

    public SolutionService(SolutionRepository solutionRepository,
                           SolutionVoteRepository voteRepository,
                           ProblemRepository problemRepository,
                           TagRepository tagRepository,
                           UserRepository userRepository,
                           SubmissionRepository submissionRepository) {
        this.solutionRepository = solutionRepository;
        this.voteRepository = voteRepository;
        this.problemRepository = problemRepository;
        this.tagRepository = tagRepository;
        this.userRepository = userRepository;
        this.submissionRepository = submissionRepository;
    }

    @Transactional(readOnly = true)
    public Page<SolutionListItem> list(String problemSlug, String language, String tagSlug,
                                       String search, SortField sort, Pageable pageable) {
        Problem problem = problemRepository.findBySlugOrFormerSlug(problemSlug)
                .orElseThrow(() -> new ResourceNotFoundException("error.problem.notFound", problemSlug));
        Specification<Solution> spec = SolutionSpecifications.publishedForProblem(problem.getId());
        if (language != null && !language.isBlank()) {
            spec = spec.and(SolutionSpecifications.hasLanguage(language));
        }
        if (tagSlug != null && !tagSlug.isBlank()) {
            spec = spec.and(SolutionSpecifications.hasTagSlug(tagSlug));
        }
        if (search != null && !search.isBlank()) {
            spec = spec.and(SolutionSpecifications.titleContains(search));
        }

        Pageable sortedPageable = PageRequest.of(
                pageable.getPageNumber(), pageable.getPageSize(), sortFor(sort));

        return solutionRepository.findAll(spec, sortedPageable).map(SolutionMapper::toListItem);
    }

    @Transactional
    public SolutionDetail get(Long id, Long viewerId) {
        Solution s = solutionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("error.solution.notFound", id));
        s.setViewsCount(s.getViewsCount() + 1);
        VoteDirection viewerVote = viewerVoteFor(s, viewerId);
        return SolutionMapper.toDetail(s, viewerVote, viewerId);
    }

    @Transactional
    public SolutionDetail create(String problemSlug, CreateSolutionRequest request, Long userId) {
        Problem problem = problemRepository.findBySlugOrFormerSlug(problemSlug)
                .orElseThrow(() -> new ResourceNotFoundException("error.problem.notFound", problemSlug));
        User author = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("error.user.notFound", userId));

        Set<String> languages = languageCodes(request.languages());

        Solution s = new Solution();
        s.setProblem(problem);
        s.setAuthor(author);
        s.setTitle(request.title());
        s.setContent(request.content());
        s.setLanguages(languages);
        s.setTags(loadTagsBySlug(request.tagSlugs()));

        if (request.fromSubmissionId() != null) {
            Submission src = submissionRepository.findById(request.fromSubmissionId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "error.submission.notFound", request.fromSubmissionId()));
            if (src.getUser() != null && userId.equals(src.getUser().getId())) {
                s.setSourceSubmission(src);
            }
        }

        Solution saved = solutionRepository.save(s);
        return SolutionMapper.toDetail(saved, null, userId);
    }

    @Transactional
    public SolutionDetail update(Long id, UpdateSolutionRequest request, Long userId, boolean isAdmin) {
        Solution s = solutionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("error.solution.notFound", id));
        if (!isAdmin && !userId.equals(s.getAuthor().getId())) {
            throw new AccessDeniedException("error.solution.access.denied");
        }

        Set<String> languages = languageCodes(request.languages());

        s.setTitle(request.title());
        s.setContent(request.content());
        s.setLanguages(languages);
        s.setTags(loadTagsBySlug(request.tagSlugs()));

        VoteDirection viewerVote = viewerVoteFor(s, userId);
        return SolutionMapper.toDetail(s, viewerVote, userId);
    }

    @Transactional
    public void delete(Long id, Long userId, boolean isAdmin) {
        Solution s = solutionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("error.solution.notFound", id));
        if (!isAdmin && !userId.equals(s.getAuthor().getId())) {
            throw new AccessDeniedException("error.solution.access.denied");
        }
        solutionRepository.delete(s);
    }

    @Transactional
    public void setPublished(Long id, boolean published) {
        Solution s = solutionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("error.solution.notFound", id));
        s.setPublished(published);
    }

    private Set<Tag> loadTagsBySlug(Set<String> tagSlugs) {
        if (tagSlugs == null || tagSlugs.isEmpty()) return new HashSet<>();
        return new HashSet<>(tagRepository.findBySlugIn(tagSlugs));
    }

    /** Each code through {@link Language#ofRequest}: stored lower-cased, an unknown one is the 400. */
    private Set<String> languageCodes(Set<String> codes) {
        Set<String> languages = new HashSet<>();
        for (String code : codes) {
            languages.add(Language.ofRequest(code).code());
        }
        return languages;
    }

    private VoteDirection viewerVoteFor(Solution s, Long viewerId) {
        if (viewerId == null) return null;
        return voteRepository.findBySolutionIdAndUserId(s.getId(), viewerId)
                .map(SolutionVote::getDirection)
                .orElse(null);
    }

    private Sort sortFor(SortField field) {
        return switch (field == null ? SortField.NET_SCORE : field) {
            case NET_SCORE -> Sort.by(Sort.Order.desc("netScore"), Sort.Order.desc("createdAt"));
            case RECENT -> Sort.by(Sort.Order.desc("createdAt"));
            case COMMENTS -> Sort.by(Sort.Order.desc("commentsCount"), Sort.Order.desc("createdAt"));
            case OLDEST -> Sort.by(Sort.Order.asc("createdAt"));
        };
    }
}
