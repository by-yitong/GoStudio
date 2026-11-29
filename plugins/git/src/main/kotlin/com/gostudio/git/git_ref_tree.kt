package com.gostudio.git

data class git_ref_tree_node(
    val name: String,
    val full_path: String,
    val is_leaf: Boolean,
    val ref: git_ref_entry?,
    val children: List<git_ref_tree_node>
)

/**
 * 分支名按 "/" 折成层级树：feature/login、feature/signup → feature ▸ login/signup。
 * 排序规则：文件夹在前，同组内按名字字典序。
 */
fun build_ref_tree(refs: List<git_ref_entry>): List<git_ref_tree_node> =
    build_ref_level(refs, "")

/** 递归构建 prefix 层之下的节点；prefix 为空串表示顶层。 */
private fun build_ref_level(refs: List<git_ref_entry>, prefix: String): List<git_ref_tree_node> {
    val leaves = mutableListOf<git_ref_entry>()
    val deeper = mutableMapOf<String, MutableList<git_ref_entry>>()
    for (ref in refs) {
        val rest = if (prefix.isEmpty()) ref.short_name else ref.short_name.removePrefix("$prefix/")
        val segment = rest.substringBefore('/')
        if (rest == segment) leaves += ref else deeper.getOrPut(segment) { mutableListOf() } += ref
    }
    val leaf_nodes = leaves.map { ref ->
        git_ref_tree_node(
            name = ref.short_name.substringAfterLast('/'),
            full_path = ref.short_name,
            is_leaf = true,
            ref = ref,
            children = emptyList()
        )
    }
    val consumed = mutableSetOf<String>()
    val folder_nodes = deeper.entries.map { (segment, group) ->
        val child_prefix = if (prefix.isEmpty()) segment else "$prefix/$segment"
        val self_leaves = leaf_nodes.filter { it.full_path == child_prefix }.onEach { consumed += it.full_path }
        git_ref_tree_node(
            name = segment,
            full_path = child_prefix,
            is_leaf = false,
            ref = null,
            children = self_leaves + build_ref_level(group, child_prefix)
        )
    }
    return folder_nodes.sortedBy { it.name } +
        leaf_nodes.filter { it.full_path !in consumed }.sortedBy { it.name }
}

/** 文件夹节点的后代叶子数（用于「feature (2)」计数）。 */
fun count_ref_leaves(node: git_ref_tree_node): Int =
    if (node.is_leaf) 1 else node.children.sumOf { count_ref_leaves(it) }
