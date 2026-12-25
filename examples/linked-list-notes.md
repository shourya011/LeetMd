# LeetCode --- Linked List Problems

Solutions are written in Java. Each code snippet is intended for the corresponding LeetCode problem and uses the required Solution class.

1. Add Two Numbers

LeetCode: 2. Add Two Numbers

Approach

Use a dummy head to build the result list. Add the two current digits and the carry, store sum % 10, and update the carry with sum / 10. Continue while either list has nodes or a carry remains.

Java Solution

```java
class Solution {
    public ListNode addTwoNumbers(ListNode l1, ListNode l2) {
        ListNode dummy = new ListNode(0);
        ListNode current = dummy;
        int carry = 0;

        while (l1 != null || l2 != null || carry != 0) {
            int sum = carry;

            if (l1 != null) {
                sum += l1.val;
                l1 = l1.next;
            }

            if (l2 != null) {
                sum += l2.val;
                l2 = l2.next;
            }

            carry = sum / 10;
            current.next = new ListNode(sum % 10);
            current = current.next;
        }

        return dummy.next;
    }
}
```

Complexity - Time: O(max(m, n)) --- each node is visited once. - Extra space: O(max(m, n)) --- for the result list.

2. Reverse Linked List

LeetCode: 206. Reverse Linked List

Approach

Iterate through the list using three pointers: - prev stores the previous node. - current stores the node being processed. - nextNode temporarily stores the next node so the rest of the list is not lost.

Reverse each link, then move forward.

Java Solution

```java
class Solution {
    public ListNode reverseList(ListNode head) {
        ListNode prev = null;
        ListNode current = head;

        while (current != null) {
            ListNode nextNode = current.next;
            current.next = prev;
            prev = current;
            current = nextNode;
        }

        return prev;
    }
}
```

Complexity - Time: O(n) --- every node is visited once. - Extra space: O(1) --- reversal is done in place.

3. Linked List Cycle

LeetCode: 141. Linked List Cycle

Approach

Use Floyd's Cycle Detection Algorithm (slow and fast pointers): - Move slow by one node. - Move fast by two nodes. - If they meet, a cycle exists. - If fast or fast.next becomes null, the list has no cycle.

Java Solution

```java
class Solution {
    public boolean hasCycle(ListNode head) {
        ListNode slow = head;
        ListNode fast = head;

        while (fast != null && fast.next != null) {
            slow = slow.next;
            fast = fast.next.next;

            if (slow == fast) {
                return true;
            }
        }

        return false;
    }
}
```

Complexity - Time: O(n) --- at most a linear number of pointer moves. - Extra space: O(1) --- only two pointers are used.

4. Linked List Cycle II

LeetCode: 142. Linked List Cycle II

Approach

First, use slow and fast pointers to detect a meeting inside the cycle. If they meet, reset one pointer to head. Then move both pointers one node at a time. Their next meeting point is the node where the cycle begins.

If the fast pointer reaches the end, there is no cycle, so return null.

Java Solution

```java
class Solution {
    public ListNode detectCycle(ListNode head) {
        ListNode slow = head;
        ListNode fast = head;

        // Phase 1: Detect whether a cycle exists.
        while (fast != null && fast.next != null) {
            slow = slow.next;
            fast = fast.next.next;

            if (slow == fast) {
                // Phase 2: Find the beginning of the cycle.
                ListNode start = head;

                while (start != slow) {
                    start = start.next;
                    slow = slow.next;
                }

                return start;
            }
        }

        return null;
    }
}
```

Complexity - Time: O(n) --- the list is traversed linearly. - Extra space: O(1) --- only pointers are used.

5. Palindrome Linked List

LeetCode: 234. Palindrome Linked List

Approach

Use the slow and fast pointer technique to find the middle of the list. Reverse the second half, then compare the first half with the reversed second half node by node.

The comparison can stop once the second-half pointer reaches null. This solution uses constant extra space.

Java Solution

```java
class Solution {
    public boolean isPalindrome(ListNode head) {
        if (head == null || head.next == null) {
            return true;
        }

        // Find the end of the first half.
        ListNode slow = head;
        ListNode fast = head;

        while (fast.next != null && fast.next.next != null) {
            slow = slow.next;
            fast = fast.next.next;
        }

        // Reverse the second half.
        ListNode secondHalf = reverse(slow.next);

        // Compare both halves.
        ListNode firstHalf = head;
        ListNode second = secondHalf;
        boolean isPalindrome = true;

        while (second != null) {
            if (firstHalf.val != second.val) {
                isPalindrome = false;
                break;
            }

            firstHalf = firstHalf.next;
            second = second.next;
        }

        // Restore the original list structure.
        slow.next = reverse(secondHalf);

        return isPalindrome;
    }

    private ListNode reverse(ListNode head) {
        ListNode prev = null;
        ListNode current = head;

        while (current != null) {
            ListNode nextNode = current.next;
            current.next = prev;
            prev = current;
            current = nextNode;
        }

        return prev;
    }
}
```

Complexity - Time: O(n) --- finding the middle, reversing, comparing, and restoring are linear operations. - Extra space: O(1) --- the list is modified in place and restored afterward.

Quick Revision

# Problem LeetCode Main Concept

1 Add Two Numbers 2 Dummy node, carry

2 Reverse Linked 206 Three pointers List

3 Linked List 141 Floyd's Cycle slow/fast pointers

4 Linked List 142 Cycle entry Cycle II detection

5 Palindrome 234 Middle, reverse, Linked List compare

Practice tip: Try writing each solution from memory first. Pay special attention to pointer movement and save current.next before reversing a link.
