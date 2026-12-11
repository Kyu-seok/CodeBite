-- V600: find-submap, text only. Edit Request #536: the study-group mind map story is dropped, so the statement asks
-- about the two binary trees directly.

UPDATE problems SET
    description = $$Given the roots of two binary trees, `root` and `subRoot`, return `true` if some node in `root` has a subtree that matches `subRoot` exactly in both shape and values, otherwise `false`. The entire `root` tree counts as one of its own subtrees.

Trees are written level by level, left to right, with `null` for a missing child (trailing `null`s left out).

**Example 1:**
```
Input: root = [9,6,7,2,4], subRoot = [6,2,4]
Output: true
Explanation: The left child of root is 6, and its subtree [6,2,4] matches subRoot exactly.
```

```diagram-tree
nodes: [9, 6, 7, 2, 4]
after: [6, 2, 4]
```

**Example 2:**
```
Input: root = [1,8,3,null,5], subRoot = [8,5]
Output: false
Explanation: Node 8 appears in root, but its child 5 hangs on the right, while subRoot has 5 on the left, so the shapes don't line up.
```$$
WHERE slug = $$find-submap$$;

UPDATE problem_translations SET
    description = $$두 이진 트리의 루트 `root`와 `subRoot`가 주어졌을 때, `root`의 어떤 노드에서 시작한 서브트리가 `subRoot`와 모양과 값 모두 정확히 일치하면 `true`, 그렇지 않으면 `false`를 반환하세요. `root` 트리 자체도 자기 자신의 서브트리로 간주합니다.

트리는 위층부터 왼쪽에서 오른쪽으로 적으며, 없는 자식은 `null`로 적습니다(끝에 남는 `null`은 생략합니다).

**예시 1:**
```
입력: root = [9,6,7,2,4], subRoot = [6,2,4]
출력: true
설명: `root`의 왼쪽 자식 `6`에서 시작한 서브트리 `[6,2,4]`가 `subRoot`와 모양과 값 모두 일치합니다.
```

```diagram-tree
nodes: [9, 6, 7, 2, 4]
after: [6, 2, 4]
```

**예시 2:**
```
입력: root = [1,8,3,null,5], subRoot = [8,5]
출력: false
설명: `root` 안에 노드 `8`이 있지만 그 자식 `5`는 오른쪽에 매달려 있고 `subRoot`에서는 왼쪽에 있어, 모양이 어긋나므로 일치하지 않습니다.
```$$
WHERE locale = 'ko'
  AND problem_id = (SELECT id FROM problems WHERE slug = $$find-submap$$);
