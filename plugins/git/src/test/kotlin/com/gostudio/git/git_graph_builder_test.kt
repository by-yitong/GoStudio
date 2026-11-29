package com.gostudio.git

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class git_graph_builder_test {

    private fun node(hash: String, vararg parents: String) =
        git_commit_node(hash, parents.toList())

    private fun build(vararg commits: git_commit_node) =
        git_graph_builder.build(commits.toList())

    @Test
    fun `linear chain keeps single lane`() {
        val rows = build(node("c3", "c2"), node("c2", "c1"), node("c1"))

        assertThat(rows).hasSize(3)
        assertThat(rows.map { it.node_lane }).containsExactly(0, 0, 0).inOrder()
        assertThat(rows.map { it.is_merge }).containsExactly(false, false, false).inOrder()

        assertThat(rows[0].active_lanes).containsExactly(0).inOrder()
        assertThat(rows[1].active_lanes).containsExactly(0).inOrder()
        assertThat(rows[2].active_lanes).containsExactly(0).inOrder()
    }

    @Test
    fun `fork puts children on different lanes`() {
        val rows = build(node("B", "A"), node("C", "A"), node("A"))

        assertThat(rows).hasSize(3)
        assertThat(rows.map { it.node_lane }).containsExactly(0, 1, 0).inOrder()

        assertThat(rows[1].active_lanes).containsExactly(0).inOrder()
        assertThat(rows[2].active_lanes).containsExactly(0).inOrder()
    }

    @Test
    fun `merge collapses lanes and flags is_merge`() {
        val rows = build(
            node("M", "A", "B"),
            node("A", "R"),
            node("B", "R"),
            node("R")
        )

        assertThat(rows).hasSize(4)
        assertThat(rows.map { it.is_merge }).containsExactly(true, false, false, false).inOrder()

        assertThat(rows[0].node_lane).isEqualTo(0)
        assertThat(rows[0].active_lanes).containsExactly(0, 1).inOrder()

        assertThat(rows[2].node_lane).isEqualTo(1)

        assertThat(rows[2].active_lanes).containsExactly(0, 1).inOrder()
        assertThat(rows[3].active_lanes).containsExactly(0).inOrder()
        assertThat(rows[3].active_lanes.size).isLessThan(rows[2].active_lanes.size)
    }

    @Test
    fun `root commit lane is released`() {
        val lone = build(node("a"))
        assertThat(lone).hasSize(1)
        assertThat(lone[0].node_lane).isEqualTo(0)
        assertThat(lone[0].active_lanes).isEmpty()

        val chain = build(node("b", "a"), node("a"))
        assertThat(chain[1].active_lanes).containsExactly(0).inOrder()
    }

    @Test
    fun `freed lane is reused by smallest number`() {
        val rows = build(
            node("H", "M"),
            node("M", "A", "B"),
            node("A", "R"),
            node("B", "R"),
            node("G", "Z"),
            node("Z", "R"),
            node("R")
        )

        assertThat(rows).hasSize(7)
        assertThat(rows[4].node_lane).isEqualTo(1)
        assertThat(rows[4].active_lanes).containsExactly(0, 1).inOrder()

        val all_lanes = rows.flatMap { it.active_lanes } + rows.map { it.node_lane }
        assertThat(all_lanes.maxOrNull()).isEqualTo(1)
    }

    @Test
    fun `parents outside loaded window terminate lane without crash`() {
        val rows = build(node("c2", "c1"), node("c1", "ghost"))

        assertThat(rows).hasSize(2)
        assertThat(rows[1].node_lane).isEqualTo(0)
        assertThat(rows[1].active_lanes).containsExactly(0).inOrder()

        val shallow_head = build(node("h", "g1", "g2"))
        assertThat(shallow_head).hasSize(1)
        assertThat(shallow_head[0].is_merge).isTrue()
        assertThat(shallow_head[0].node_lane).isEqualTo(0)
        assertThat(shallow_head[0].active_lanes).isEmpty()
    }

    @Test
    fun `empty input yields empty output`() {
        assertThat(git_graph_builder.build(emptyList())).isEmpty()
    }

    @Test
    fun `thousand commits with merges build under 100ms`() {
        val commits = ArrayList<git_commit_node>(1000)
        for (i in 0 until 1000) {
            val parents = when {
                i == 999 -> emptyList()
                i % 10 == 0 && i + 2 <= 999 -> listOf("c${i + 1}", "c${i + 2}")
                else -> listOf("c${i + 1}")
            }
            commits.add(git_commit_node("c$i", parents))
        }
        val merge_count = commits.count { it.parents.size >= 2 }
        assertThat(merge_count).isAtLeast(90)

        val start = System.currentTimeMillis()
        val rows = git_graph_builder.build(commits)
        val elapsed = System.currentTimeMillis() - start

        assertThat(rows).hasSize(1000)
        assertThat(elapsed).isLessThan(100)
    }

    @Test
    fun `adjacent rows stay visually continuous`() {
        val rnd = java.util.Random(42)
        val commits = ArrayList<git_commit_node>(20)
        for (i in 0 until 20) {
            val parents = ArrayList<Int>()
            if (i < 19) parents.add(i + 1)
            if (i < 19 && i + 2 <= 19 && rnd.nextDouble() < 0.3) {
                parents.add(i + 2)
            }
            commits.add(git_commit_node("c$i", parents.map { "c$it" }))
        }
        val rows = git_graph_builder.build(commits)
        assertThat(rows).hasSize(20)

        for (row in rows) {
            assertThat(row.active_lanes).isEqualTo(row.active_lanes.distinct().sorted())
        }

        val window = commits.map { it.hash }.toSet()

        for (i in 0 until 19) {
            val current = rows[i].active_lanes.toSet()
            val next = rows[i + 1].active_lanes.toSet()

            val vanished = current - next
            assertThat(vanished.filter { it != rows[i].node_lane }).isEmpty()

            val in_window_parents = commits[i + 1].parents.count { it in window }
            val node_is_new_tip = rows[i + 1].node_lane !in current
            val newborn_bound = maxOf(0, in_window_parents - 1) + if (node_is_new_tip) 1 else 0
            assertThat((next - current).size).isAtMost(newborn_bound)
        }
    }
}
