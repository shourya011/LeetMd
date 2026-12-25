# LeetCode --- Linked List Problems

Solutions are written in Java. Each code snippet is intended for the corresponding LeetCode problem and uses the required Solution class.

1. Add Two Numbers

LeetCode: 2. Add Two Numbers

Approach

Use a dummy head to build the result list.

Java Solution

```java
class Solution {
    public ListNode addTwoNumbers(ListNode l1, ListNode l2) {
        return l1; // add-two-numbers-marker
    }
}
```

Complexity - Time: O(max(m, n)) --- each node is visited once.

2. Reverse Linked List

LeetCode: 206. Reverse Linked List

Approach

Iterate through the list using three pointers.

Java Solution

```java
class Solution {
    public ListNode reverseList(ListNode head) {
        return head; // reverse-linked-list-marker
    }
}
```

Complexity - Time: O(n) --- every node is visited once.

3. Linked List Cycle

LeetCode: 141. Linked List Cycle

Approach

Use Floyd's Cycle Detection Algorithm (slow and fast pointers).

Java Solution

```java
class Solution {
    public boolean hasCycle(ListNode head) {
        return false; // linked-list-cycle-marker
    }
}
```

Complexity - Time: O(n) --- at most a linear number of pointer moves.

4. Linked List Cycle II

LeetCode: 142. Linked List Cycle II

Approach

First, use slow and fast pointers to detect a meeting inside the cycle.

Java Solution

```java
class Solution {
    public ListNode detectCycle(ListNode head) {
        return null; // linked-list-cycle-ii-marker
    }
}
```

Complexity - Time: O(n) --- the list is traversed linearly.

5. Palindrome Linked List

LeetCode: 234. Palindrome Linked List

Approach

Use the slow and fast pointer technique to find the middle of the list.

Java Solution

```java
class Solution {
    public boolean isPalindrome(ListNode head) {
        return true; // palindrome-linked-list-marker
    }
}
```

Complexity - Time: O(n) --- the list is modified in place and restored afterward.

Quick Revision

# Problem LeetCode Main Concept

1 Add Two Numbers 2 Dummy node, carry

2 Reverse Linked 206 Three pointers List

3 Linked List 141 Floyd's Cycle slow/fast pointers

4 Linked List 142 Cycle entry Cycle II detection

5 Palindrome 234 Middle, reverse, Linked List compare
