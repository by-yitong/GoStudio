package com.gostudio.git

data class git_commit_node(val hash: String, val parents: List<String>)

data class git_graph_row(
    val node_lane: Int,
    val active_lanes: List<Int>,
    val is_merge: Boolean
)

object git_graph_builder {

    /**
     * commits 按时间新→旧排列；parents 指向更早的提交。
     * 返回与 commits 等长等序的逐行布局；空输入返回空列表。
     */
    fun build(commits: List<git_commit_node>): List<git_graph_row> {
        if (commits.isEmpty()) return emptyList()

        val window = HashSet<String>(commits.size * 2)
        for (commit in commits) window.add(commit.hash)

        val reserved_lane = HashMap<String, Int>()
        val occupied = HashSet<Int>()

        val rows = ArrayList<git_graph_row>(commits.size)

        fun min_free_lane(): Int {
            var lane = 0
            while (lane in occupied) lane++
            return lane
        }

        for (commit in commits) {
            val entering = HashSet(occupied)

            val claimed = reserved_lane.remove(commit.hash)
            val node_lane = if (claimed != null) {
                occupied.remove(claimed)
                claimed
            } else {
                min_free_lane()
            }

            for ((index, parent) in commit.parents.withIndex()) {
                if (parent !in window) continue
                if (reserved_lane.containsKey(parent)) continue
                val lane = if (index == 0) node_lane else min_free_lane()
                reserved_lane[parent] = lane
                occupied.add(lane)
            }

            entering.addAll(occupied)
            rows.add(
                git_graph_row(
                    node_lane = node_lane,
                    active_lanes = entering.sorted(),
                    is_merge = commit.parents.size >= 2
                )
            )
        }
        return rows
    }
}
