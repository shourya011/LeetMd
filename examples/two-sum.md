# Two Sum

Problem URL: https://leetcode.com/problems/two-sum/
Language: Java
Difficulty: Easy
Tags: array, hash-table

```java
class Solution {
    public int[] twoSum(int[] nums, int target) {
        java.util.Map<Integer, Integer> seen = new java.util.HashMap<>();
        for (int i = 0; i < nums.length; i++) {
            int need = target - nums[i];
            if (seen.containsKey(need)) {
                return new int[] { seen.get(need), i };
            }
            seen.put(nums[i], i);
        }
        // The problem guarantees exactly one solution, so this is unreachable.
        throw new IllegalArgumentException("No two sum solution");
    }
}
```
