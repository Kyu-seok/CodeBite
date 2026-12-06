package com.codebite.problem;

import com.codebite.judge.Language;
import com.codebite.judge.program.ProblemAssets;
import com.codebite.problem.service.RecallSets;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every Recall Set (GLOSSARY.md, ADR 0016) is well formed. A file {@code recall-sets/<slug>.json}
 * is named for a problem's current Slug (not a Former Slug) and holds:
 * <pre>
 * { "questions": [                                  6 to 10, ids unique
 *     { "id": "loop-bound",                         a short hand-written slug, kept when the wording changes
 *       "kind": "approach" | "boundary" | "edge-case" | "complexity",
 *       "prompt": { "en": "...", "ko": "..." },
 *       "choices": [                                3 to 5, ids unique, exactly one "right": true
 *         { "id": "a", "right": true,
 *           "text": { "en": "...", "ko": "..." },   either text,
 *           "code": { "python": { "source": "...", "lines": [from, to] },
 *                     "java": ..., "javascript": ..., "cpp": ... },   or a snippet in every Language
 *           "explanation": { "en": "...", "ko": "..." } } ] } ] }
 * </pre>
 * A snippet's {@code source} is a complete {@code Solution} class that can go into the Driver, and
 * {@code lines} the 1-based, inclusive range of it the page shows. Its {@code Solution} defines
 * every method the current Starter Code's does for that Language, so a Restatement that renames
 * one fails here until the set's snippets follow. Whether each code choice passes or fails the
 * Test Cases as claimed is the authoring script's check, not this one's: it needs the judges.
 */
class RecallSetsAreWellFormedTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final MigratedDatabase DATABASE = new MigratedDatabase("recall-sets-are-well-formed");
    private static final RecallSets RECALL_SETS = new RecallSets();
    private static final Set<String> KINDS = Set.of("approach", "boundary", "edge-case", "complexity");
    private static final List<String> LOCALES = List.of("en", "ko");
    private static final int MIN_QUESTIONS = 6;
    private static final int MAX_QUESTIONS = 10;
    private static final int MIN_CHOICES = 3;
    private static final int MAX_CHOICES = 5;

    private static final Set<String> CURRENT_SLUGS = new HashSet<>();
    private static ProblemAssets assets;

    @BeforeAll
    static void migrate() throws SQLException {
        DATABASE.migrate();
        DATABASE.query("SELECT slug FROM problems", row -> CURRENT_SLUGS.add(row.getString(1)));
        assets = new ProblemAssets();
    }

    @Test
    void everyRecallSetIsWellFormed() {
        assertFalse(RECALL_SETS.slugs().isEmpty(), "No Recall Sets under recall-sets/");
        List<String> problems = new ArrayList<>();
        for (String slug : RECALL_SETS.slugs()) {
            problems.addAll(problems(slug, RECALL_SETS.of(slug).orElseThrow(), CURRENT_SLUGS, assets.starters(slug)));
        }
        assertTrue(problems.isEmpty(), "Malformed Recall Sets (recall-sets/<slug>.json):\n" + String.join("\n", problems));
    }

    // ---- each rule, against a fixture set that is well formed until one thing is broken ----

    private static final String SLUG = "pair-sum";

    private static final Map<Language, String> STARTERS = Map.of(
            Language.PYTHON, """
                    from typing import List

                    class Solution:
                        def pairSum(self, nums: List[int], target: int) -> int:
                            # Write your solution here
                            pass
                    """,
            Language.JAVA, """
                    class Solution {
                        public int pairSum(int[] nums, int target) {
                            // Write your solution here
                        }
                    }
                    """,
            Language.JAVASCRIPT, """
                    class Solution {
                        /**
                         * @param {number[]} nums
                         * @return {number}
                         */
                        pairSum(nums, target) {
                            // Write your solution here
                        }
                    }
                    """,
            Language.CPP, """
                    class Solution {
                    public:
                        int pairSum(vector<int>& nums, int target) {
                            // Write your solution here
                        }
                    };
                    """);

    @Test
    void theFixtureIsWellFormed() {
        assertThat(problems(SLUG, fixture(), Set.of(SLUG), STARTERS)).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "too few questions          | pair-sum: 5 questions, not 6 to 10",
            "too many questions         | pair-sum: 11 questions, not 6 to 10",
            "duplicate question id      | pair-sum: question q1: id used by more than one question",
            "unknown kind               | pair-sum: question q1: kind \"trivia\" is not one of",
            "too few choices            | pair-sum: question q2: 2 choices, not 3 to 5",
            "too many choices           | pair-sum: question q2: 6 choices, not 3 to 5",
            "no right choice            | pair-sum: question q2: 0 right choices, not exactly one",
            "two right choices          | pair-sum: question q2: 2 right choices, not exactly one",
            "duplicate choice id        | pair-sum: question q2: choice b: id used by more than one choice",
            "missing Korean prompt      | pair-sum: question q2: prompt has no ko",
            "missing English text       | pair-sum: question q2: choice b: text has no en",
            "missing Korean explanation | pair-sum: question q2: choice c: explanation has no ko",
            "neither text nor code      | pair-sum: question q2: choice c: neither text nor code",
            "both text and code         | pair-sum: question q1: choice a: both text and code",
            "code missing a language    | pair-sum: question q1: choice b: code has no cpp",
            "unknown code language      | pair-sum: question q1: choice b: code has an unknown language \"ruby\"",
            "snippet with no source     | pair-sum: question q1: choice a: java snippet has no source",
            "lines out of range         | pair-sum: question q1: choice a: python lines [2,99] are not inside its 6 lines",
            "renamed method             | pair-sum: question q1: choice c: java snippet's Solution lacks pairSum, which the Starter Code defines",
            "Former Slug                | pair-sum: no problem's current Slug is pair-sum",
    })
    void aBrokenRuleIsNamed(String breakage, String expected) {
        ObjectNode set = fixture();
        Set<String> slugs = Set.of(SLUG);
        ArrayNode questions = (ArrayNode) set.get("questions");
        ObjectNode q1 = (ObjectNode) questions.get(0);
        ObjectNode q2 = (ObjectNode) questions.get(1);
        ArrayNode q2Choices = (ArrayNode) q2.get("choices");
        Consumer<Integer> addQuestions = n -> {
            for (int i = 0; i < n; i++) questions.add(textQuestion("extra-" + i));
        };
        switch (breakage) {
            case "too few questions" -> questions.remove(5);
            case "too many questions" -> addQuestions.accept(5);
            case "duplicate question id" -> q2.put("id", "q1");
            case "unknown kind" -> q1.put("kind", "trivia");
            case "too few choices" -> q2Choices.remove(2);
            case "too many choices" -> {
                for (int i = 0; i < 3; i++) q2Choices.add(textChoice("x" + i, false));
            }
            case "no right choice" -> ((ObjectNode) q2Choices.get(0)).put("right", false);
            case "two right choices" -> ((ObjectNode) q2Choices.get(1)).put("right", true);
            case "duplicate choice id" -> ((ObjectNode) q2Choices.get(2)).put("id", "b");
            case "missing Korean prompt" -> ((ObjectNode) q2.get("prompt")).remove("ko");
            case "missing English text" -> ((ObjectNode) q2Choices.get(1).get("text")).put("en", " ");
            case "missing Korean explanation" -> ((ObjectNode) q2Choices.get(2).get("explanation")).remove("ko");
            case "neither text nor code" -> ((ObjectNode) q2Choices.get(2)).remove("text");
            case "both text and code" -> ((ObjectNode) q1.get("choices").get(0)).set("text", localized("Both"));
            case "code missing a language" -> ((ObjectNode) q1.get("choices").get(1).get("code")).remove("cpp");
            case "unknown code language" -> ((ObjectNode) q1.get("choices").get(1).get("code"))
                    .set("ruby", snippet("class Solution\nend", 1, 2));
            case "snippet with no source" -> ((ObjectNode) q1.get("choices").get(0).get("code").get("java")).remove("source");
            case "lines out of range" -> ((ObjectNode) q1.get("choices").get(0).get("code").get("python"))
                    .set("lines", JSON.createArrayNode().add(2).add(99));
            case "renamed method" -> ((ObjectNode) q1.get("choices").get(2).get("code").get("java")).put("source",
                    "class Solution {\n    public int pairTotal(int[] nums, int target) {\n        return 0;\n    }\n}");
            case "Former Slug" -> slugs = Set.of("pair-total");
            default -> throw new IllegalArgumentException(breakage);
        }

        assertThat(problems(SLUG, set, slugs, STARTERS)).anySatisfy(p -> assertThat(p).startsWith(expected));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "python with a helper and a nested function | python",
            "java with a helper, a loop and a lambda    | java",
            "javascript with a helper and a loop        | javascript",
            "cpp with a const helper and a lambda       | cpp",
    })
    void aSnippetsMethodsAreThoseItsSolutionDefines(String name, String code) {
        Language language = Language.fromCode(code).orElseThrow();
        String source = switch (language) {
            case PYTHON -> """
                    class ListNode:
                        def __init__(self, val=0):
                            self.val = val

                    class Solution:
                        def pairSum(self, nums, target):
                            def inner(x):
                                return x
                            return self._helper(nums)

                        def _helper(self, nums):
                            return 0
                    """;
            case JAVA -> """
                    class Solution {
                        // void notAMethod() {}
                        private final String s = "{";
                        public int pairSum(int[] nums, int target) {
                            for (int i = 0; i < nums.length; i++) {
                                if (nums[i] == target) return i;
                            }
                            Runnable r = () -> { helper(); };
                            return helper();
                        }
                        private static int helper() throws Exception { return 0; }
                    }
                    """;
            case JAVASCRIPT -> """
                    class ListNode { constructor(v) { this.v = v; } other() {} }
                    class Solution {
                        pairSum(nums, target) {
                            for (let i = 0; i < nums.length; i++) {
                                if (nums[i] === target) return i;
                            }
                            return this.helper();
                        }
                        helper() { return 0; }
                    }
                    """;
            case CPP -> """
                    class Solution {
                    public:
                        int pairSum(vector<int>& nums, int target) {
                            auto f = [&](int x) { return x; };
                            while (true) { break; }
                            return helper(nums);
                        }
                    private:
                        int helper(const vector<int>& nums) const { return 0; }
                        long long total = 0;
                    };
                    """;
        };
        Set<String> expected = language == Language.PYTHON ? Set.of("pairSum", "_helper") : Set.of("pairSum", "helper");
        assertThat(solutionMethods(language, source)).isEqualTo(expected);
    }

    // ---- the checks ----

    /** What is wrong with the Recall Set filed under {@code slug}, one line each, naming its question and choice. */
    static List<String> problems(String slug, JsonNode set, Set<String> currentSlugs, Map<Language, String> starters) {
        List<String> problems = new ArrayList<>();
        if (!currentSlugs.contains(slug)) {
            problems.add(slug + ": no problem's current Slug is " + slug + " (a Restatement renames the file too)");
        }
        JsonNode questions = set.path("questions");
        if (!questions.isArray()) {
            problems.add(slug + ": no questions array");
            return problems;
        }
        if (questions.size() < MIN_QUESTIONS || questions.size() > MAX_QUESTIONS) {
            problems.add(slug + ": " + questions.size() + " questions, not " + MIN_QUESTIONS + " to " + MAX_QUESTIONS);
        }
        Map<Language, Set<String>> starterMethods = new EnumMap<>(Language.class);
        starters.forEach((language, code) -> starterMethods.put(language, solutionMethods(language, code)));
        Set<String> questionIds = new HashSet<>();
        for (JsonNode question : questions) {
            String id = question.path("id").asText("");
            String q = slug + ": question " + (id.isBlank() ? "?" : id) + ": ";
            if (id.isBlank()) problems.add(q + "no id");
            else if (!questionIds.add(id)) problems.add(q + "id used by more than one question");
            String kind = question.path("kind").asText("");
            if (!KINDS.contains(kind)) problems.add(q + "kind \"" + kind + "\" is not one of " + new java.util.TreeSet<>(KINDS));
            localizedProblems(question.path("prompt"), "prompt").forEach(p -> problems.add(q + p));
            choiceProblems(q, question.path("choices"), starterMethods, problems);
        }
        return problems;
    }

    private static void choiceProblems(String q, JsonNode choices, Map<Language, Set<String>> starterMethods, List<String> problems) {
        if (!choices.isArray() || choices.size() < MIN_CHOICES || choices.size() > MAX_CHOICES) {
            problems.add(q + choices.size() + " choices, not " + MIN_CHOICES + " to " + MAX_CHOICES);
        }
        int right = 0;
        Set<String> choiceIds = new HashSet<>();
        for (JsonNode choice : choices) {
            String id = choice.path("id").asText("");
            String c = q + "choice " + (id.isBlank() ? "?" : id) + ": ";
            if (id.isBlank()) problems.add(c + "no id");
            else if (!choiceIds.add(id)) problems.add(c + "id used by more than one choice");
            if (choice.path("right").asBoolean(false)) right++;
            boolean hasText = choice.has("text");
            boolean hasCode = choice.has("code");
            if (hasText && hasCode) problems.add(c + "both text and code");
            else if (!hasText && !hasCode) problems.add(c + "neither text nor code");
            else if (hasText) localizedProblems(choice.path("text"), "text").forEach(p -> problems.add(c + p));
            else codeProblems(choice.path("code"), starterMethods).forEach(p -> problems.add(c + p));
            localizedProblems(choice.path("explanation"), "explanation").forEach(p -> problems.add(c + p));
        }
        if (right != 1) problems.add(q + right + " right choices, not exactly one");
    }

    private static List<String> localizedProblems(JsonNode text, String what) {
        List<String> problems = new ArrayList<>();
        for (String locale : LOCALES) {
            if (text.path(locale).asText("").isBlank()) problems.add(what + " has no " + locale);
        }
        return problems;
    }

    private static List<String> codeProblems(JsonNode code, Map<Language, Set<String>> starterMethods) {
        List<String> problems = new ArrayList<>();
        code.fieldNames().forEachRemaining(name -> {
            if (Language.fromCode(name).filter(l -> l.code().equals(name)).isEmpty()) {
                problems.add("code has an unknown language \"" + name + "\"");
            }
        });
        for (Language language : Language.values()) {
            JsonNode snippet = code.path(language.code());
            if (snippet.isMissingNode()) {
                problems.add("code has no " + language.code());
                continue;
            }
            String source = snippet.path("source").asText("");
            if (source.isBlank()) {
                problems.add(language.code() + " snippet has no source");
                continue;
            }
            int lineCount = source.split("\n", -1).length;
            JsonNode lines = snippet.path("lines");
            int from = lines.path(0).asInt(0);
            int to = lines.path(1).asInt(0);
            if (!lines.isArray() || lines.size() != 2 || from < 1 || to < from || to > lineCount) {
                problems.add(language.code() + " lines " + lines + " are not inside its " + lineCount + " lines");
            }
            Set<String> defined = solutionMethods(language, source);
            for (String method : starterMethods.getOrDefault(language, Set.of())) {
                if (!defined.contains(method)) {
                    problems.add(language.code() + " snippet's Solution lacks " + method + ", which the Starter Code defines");
                }
            }
        }
        return problems;
    }

    // ---- the methods a Solution class defines ----

    private static final Pattern PYTHON_DEF = Pattern.compile("^(\\s+)def\\s+(\\w+)\\s*\\(");
    private static final Pattern BRACE_METHOD_NAME = Pattern.compile("(\\w+)\\s*\\(");
    private static final Set<String> NOT_METHODS = Set.of("if", "for", "while", "switch", "catch", "synchronized",
            "return", "new", "sizeof", "Solution", "constructor");

    /** The names of the methods the source's {@code Solution} class defines directly (not nested ones). */
    static Set<String> solutionMethods(Language language, String source) {
        return language == Language.PYTHON ? pythonMethods(source) : braceMethods(source);
    }

    private static Set<String> pythonMethods(String source) {
        Set<String> methods = new LinkedHashSet<>();
        String bodyIndent = null;
        boolean inSolution = false;
        for (String line : source.split("\n")) {
            if (line.isBlank()) continue;
            boolean topLevel = !Character.isWhitespace(line.charAt(0));
            if (topLevel) {
                inSolution = line.matches("class\\s+Solution\\b.*");
                bodyIndent = null;
                continue;
            }
            if (!inSolution) continue;
            String indent = line.substring(0, line.length() - line.stripLeading().length());
            if (bodyIndent == null) bodyIndent = indent;
            Matcher def = PYTHON_DEF.matcher(line);
            if (indent.equals(bodyIndent) && def.find()) methods.add(def.group(2));
        }
        return methods;
    }

    /** Java, JavaScript and C++: each header that opens a block directly inside {@code class Solution}. */
    private static Set<String> braceMethods(String source) {
        String code = source
                .replaceAll("(?s)/\\*.*?\\*/", " ")
                .replaceAll("//[^\n]*", " ")
                .replaceAll("\"(?:\\\\.|[^\"\\\\])*\"", "\"\"")
                .replaceAll("'(?:\\\\.|[^'\\\\])'", "''");
        Matcher start = Pattern.compile("\\bclass\\s+Solution\\b[^{]*\\{").matcher(code);
        Set<String> methods = new LinkedHashSet<>();
        if (!start.find()) return methods;
        int depth = 1;
        StringBuilder header = new StringBuilder();
        for (int i = start.end(); i < code.length() && depth > 0; i++) {
            char ch = code.charAt(i);
            if (ch == '{') {
                if (depth == 1) {
                    Matcher name = BRACE_METHOD_NAME.matcher(header);
                    if (!header.toString().contains("=") && name.find() && !NOT_METHODS.contains(name.group(1))) {
                        methods.add(name.group(1));
                    }
                }
                depth++;
            } else if (ch == '}') {
                depth--;
                if (depth == 1) header.setLength(0);
            } else if (depth == 1) {
                if (ch == ';') header.setLength(0);
                else header.append(ch);
            }
        }
        return methods;
    }

    // ---- the fixture: six questions, q1 with code choices, the rest with text ----

    private static ObjectNode fixture() {
        ObjectNode set = JSON.createObjectNode();
        ArrayNode questions = set.putArray("questions");
        ObjectNode q1 = questions.addObject();
        q1.put("id", "q1").put("kind", "boundary").set("prompt", localized("Which loop bound is right?"));
        ArrayNode choices = q1.putArray("choices");
        choices.add(codeChoice("a", true, "i < n"));
        choices.add(codeChoice("b", false, "i <= n"));
        choices.add(codeChoice("c", false, "i < n - 1"));
        for (int i = 2; i <= 6; i++) questions.add(textQuestion("q" + i));
        return set;
    }

    private static ObjectNode textQuestion(String id) {
        ObjectNode question = JSON.createObjectNode();
        question.put("id", id).put("kind", "approach").set("prompt", localized("Given the constraint, which approach?"));
        ArrayNode choices = question.putArray("choices");
        choices.add(textChoice("a", true));
        choices.add(textChoice("b", false));
        choices.add(textChoice("c", false));
        return question;
    }

    private static ObjectNode textChoice(String id, boolean right) {
        ObjectNode choice = JSON.createObjectNode();
        choice.put("id", id).put("right", right);
        choice.set("text", localized("Choice " + id));
        choice.set("explanation", localized("Because " + id));
        return choice;
    }

    private static ObjectNode codeChoice(String id, boolean right, String condition) {
        ObjectNode choice = JSON.createObjectNode();
        choice.put("id", id).put("right", right);
        ObjectNode code = choice.putObject("code");
        code.set("python", snippet("""
                class Solution:
                    def pairSum(self, nums, target):
                        n = len(nums)
                        i = 0
                        return i
                """, 2, 4));
        code.set("java", snippet("class Solution {\n    public int pairSum(int[] nums, int target) {\n        int n = nums.length;\n        for (int i = 0; " + condition + "; i++) {}\n        return 0;\n    }\n}", 3, 4));
        code.set("javascript", snippet("class Solution {\n    pairSum(nums, target) {\n        const n = nums.length;\n        for (let i = 0; " + condition + "; i++) {}\n        return 0;\n    }\n}", 3, 4));
        code.set("cpp", snippet("class Solution {\npublic:\n    int pairSum(vector<int>& nums, int target) {\n        int n = nums.size();\n        for (int i = 0; " + condition + "; i++) {}\n        return 0;\n    }\n};", 4, 5));
        choice.set("explanation", localized("Because " + id));
        return choice;
    }

    private static ObjectNode snippet(String source, int from, int to) {
        ObjectNode snippet = JSON.createObjectNode();
        snippet.put("source", source);
        snippet.set("lines", JSON.createArrayNode().add(from).add(to));
        return snippet;
    }

    private static ObjectNode localized(String en) {
        ObjectNode text = JSON.createObjectNode();
        text.put("en", en);
        text.put("ko", "(ko) " + en);
        return text;
    }
}
