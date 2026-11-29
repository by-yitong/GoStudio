package com.gostudio.git

import java.io.File

private val clone_dialog_url_pattern = Regex(
    """^(?:https?://[\w.-]+(?::\d+)?(?:/[\w.-]+)+/?|ssh://git@[\w.-]+(?::\d+)?(?:/[\w.-]+)+|git@[\w.-]+:[\w.-]+(?:/[\w.-]+)*)$""",
    RegexOption.IGNORE_CASE
)

private val clone_https_pattern = Regex(
    """^https?://([\w.-]+)(?::\d+)?/(?:[\w.-]+/)*([\w.-]+?)(?:\.git)?/?$""",
    RegexOption.IGNORE_CASE
)

private val clone_ssh_pattern = Regex(
    """^(?:ssh://)?git@([\w.-]+)(?::\d+)?[/:](?:[\w.-]+/)*([\w.-]+?)(?:\.git)?$""",
    RegexOption.IGNORE_CASE
)

/** 校验仓库地址格式,支持 https://、ssh:// 与 git@host:path 三种写法。 */
internal fun is_valid_repository_url(repository_url: String): Boolean =
    clone_dialog_url_pattern.matches(repository_url.trim())

/** 从仓库 URL 推导默认目录名(取路径最后一段),清洗非法字符;解析不出时返回 null。 */
internal fun clone_base_name(repository_url: String): String? {
    val url = repository_url.trim()
    val match = clone_https_pattern.find(url) ?: clone_ssh_pattern.find(url) ?: return null
    val raw_name = match.groupValues[2].ifBlank { "github-project" }
    return raw_name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        .replace(Regex("^[.]*"), "")
        .ifBlank { "github-project" }
}

/** 解析克隆目标目录:同名目录已存在时依次尝试追加 -1、-2 后缀,保证不覆盖已有项目。 */
internal fun resolve_clone_target(projects_root: File, base_name: String): File {
    var candidate = File(projects_root, base_name)
    var index = 1
    while (candidate.exists()) {
        candidate = File(projects_root, "${base_name}-${index++}")
    }
    return candidate
}

/** 把用户输入的名称清洗成安全目录名:非法字符换成下划线、去掉首部点号,清完为空时用 fallback。 */
internal fun sanitize_directory_name(name: String, fallback: String): String =
    name.trim().replace(Regex("[^A-Za-z0-9._-]"), "_")
        .replace(Regex("^[.]*"), "")
        .ifBlank { fallback }

/** 判断目录根下是否有 go.mod,克隆完成后据此拒绝非 Go 项目。 */
internal fun has_go_mod(project_dir: File): Boolean = File(project_dir, "go.mod").isFile
