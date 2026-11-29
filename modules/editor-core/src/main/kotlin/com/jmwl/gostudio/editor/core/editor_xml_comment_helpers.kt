package com.jmwl.gostudio.editor.core

private const val xml_comment_open = "<!--"
private const val xml_comment_close = "-->"

/** 对某一行的编辑：把第 [line] 行 [column, column + removed_length) 的内容换成 [inserted_text]。不跨行。 */
data class xml_block_comment_edit(
    val line: Int,
    val column: Int,
    val removed_length: Int,
    val inserted_text: String
)

/**
 * 选区（或光标所在行）的注释切换结果：
 * - [should_uncomment]：false = 把内容包进注释，true = 去掉包着它的注释，浮动条据此决定画哪个图标；
 * - [edits]：点下去要做的编辑，已按从后往前排好，照顺序应用即可（先改靠后的，前面编辑的列号才不会被挪动）。
 */
data class xml_block_comment_state(
    val should_uncomment: Boolean,
    val edits: List<xml_block_comment_edit>
)

/**
 * XML 文件（layout.xml 等界面布局）的「注释/取消注释」：块注释 `<!-- -->` 的纯文本逻辑，
 * 与 `//` 行注释的 [create_line_comment_state] 并列，由调用方按文件类型分流。
 *
 * 行注释那套在 XML 里不能用：`// ` 不是 XML 注释，编辑器不会当注释高亮，控件也照样被解析出来
 * （运行时和控件声明生成都只认 `<!-- -->`）。
 *
 * 这里用一对定界符把选中的行整个包住。单行、多行是同一种写法，保持原缩进：
 *
 * ```
 * <!-- <Button id="btn" text="登录"/> -->
 * <!-- <LinearLayout orientation="vertical">
 *     <Button id="btn" text="登录"/>
 * </LinearLayout> -->
 * ```
 *
 * - 空行不参与：选区首尾的空行留在注释外，中间的空行原样包进去。
 * - 取消注释：内容整个落在一条注释里时（光标停在多行注释中间的行也算），去掉包着它的那对定界符，
 *   连同注释时加的那个空格；其余内容逐字节不变，所以和注释互为逆操作。
 * - 内容里有 `--`（包括已有的注释定界符）时不处理，返回 null。XML 注释内禁止出现 `--`，
 *   注释也不能嵌套，硬包出来的是坏文档：解析器可能直接报错；套在已有注释外面时，
 *   运行时剔除到内层的 `-->` 就停了，剩下半截标签把布局弄坏。所以宁可这几下点了没反应。
 *
 * @param lines 整个文档的各行文本（不含换行符）。判断内容是否已经在注释里，要看它前面的行。
 * @param start_line 目标行的起点（含）。没有选区时就是光标所在行。
 * @param end_line 目标行的终点（含）。
 */
fun create_xml_block_comment_state(
    lines: List<String>,
    start_line: Int,
    end_line: Int
): xml_block_comment_state? {
    if (lines.isEmpty()) return null
    val first_line = minOf(start_line, end_line).coerceIn(0, lines.lastIndex)
    val last_line = maxOf(start_line, end_line).coerceIn(0, lines.lastIndex)

    val target = find_xml_comment_target(lines, first_line, last_line) ?: return null
    val enclosing_comment = find_xml_comment_around(lines, target)
    return when {
        enclosing_comment != null -> create_xml_unwrap_state(lines, enclosing_comment)
        contains_double_hyphen(lines, target) -> null
        else -> create_xml_wrap_state(target)
    }
}

/** 要包进注释的内容范围：首个非空行的第一个非空白字符，到末个非空行最后一个非空白字符之后（不含）。 */
private data class xml_comment_target(
    val first_line: Int,
    val first_column: Int,
    val last_line: Int,
    val last_column: Int
)

private fun find_xml_comment_target(lines: List<String>, from_line: Int, to_line: Int): xml_comment_target? {
    val first_line = (from_line..to_line).firstOrNull { line -> lines[line].isNotBlank() } ?: return null
    val last_line = (from_line..to_line).last { line -> lines[line].isNotBlank() }
    return xml_comment_target(
        first_line = first_line,
        first_column = lines[first_line].indexOfFirst { char -> !char.isWhitespace() },
        last_line = last_line,
        last_column = lines[last_line].indexOfLast { char -> !char.isWhitespace() } + 1
    )
}

/** 一条注释的范围：从 [open_line] 行 [open_column] 列的 `<!--` 起，到 `-->` 之后（不含）止。 */
private data class xml_comment_range(
    val open_line: Int,
    val open_column: Int,
    /** 注释没闭合时为 null：按 XML 语义，注释一直延伸到文末。 */
    val close_line: Int?,
    val close_column: Int?
)

/**
 * 把 [target] 整个包住的那条注释，没有则返回 null。
 *
 * 从文档开头依次找 `<!--` / `-->`，口径与运行时剔除注释、TextMate 高亮一致：
 * `<!--` 之后到第一个 `-->` 算注释。注释不嵌套（注释里再出现的 `<!--` 不算），注释外面的 `-->` 也不算。
 */
private fun find_xml_comment_around(lines: List<String>, target: xml_comment_target): xml_comment_range? {
    var open_line = -1
    var open_column = -1
    for (line in lines.indices) {
        val line_text = lines[line]
        var column = 0
        while (true) {
            if (open_line < 0) {
                val open = line_text.indexOf(xml_comment_open, column)
                if (open < 0) break
                // 这条注释开始得比目标晚，包不住目标
                if (line > target.first_line || (line == target.first_line && open > target.first_column)) {
                    return null
                }
                open_line = line
                open_column = open
                column = open + xml_comment_open.length
            } else {
                val close = line_text.indexOf(xml_comment_close, column)
                if (close < 0) break
                val close_column = close + xml_comment_close.length
                // 目标在这条注释结束之前（或正好在结束处）就完了：目标整个在注释里
                if (line > target.last_line || (line == target.last_line && target.last_column <= close_column)) {
                    return xml_comment_range(open_line, open_column, line, close_column)
                }
                // 这条注释在目标结束前就闭合了，目标有一部分在它外面，接着往后找
                open_line = -1
                column = close_column
            }
        }
        // 已经扫过目标起始行却不在注释里：目标不在任何注释里
        if (open_line < 0 && line > target.first_line) return null
    }
    // 到文末都没等到 `-->`：注释没闭合
    return if (open_line < 0) null else xml_comment_range(open_line, open_column, null, null)
}

/** [target] 范围内（首尾行只算范围里的部分，中间行算整行）有没有 `--`。 */
private fun contains_double_hyphen(lines: List<String>, target: xml_comment_target): Boolean {
    for (line in target.first_line..target.last_line) {
        val line_text = lines[line]
        val from = if (line == target.first_line) target.first_column else 0
        val to = if (line == target.last_line) target.last_column else line_text.length
        val found = line_text.indexOf("--", from)
        if (found != -1 && found + 2 <= to) return true
    }
    return false
}

/** 注释：内容前插 `<!-- `，内容后插 ` -->`。 */
private fun create_xml_wrap_state(target: xml_comment_target): xml_block_comment_state {
    return xml_block_comment_state(
        should_uncomment = false,
        edits = listOf(
            xml_block_comment_edit(
                line = target.last_line,
                column = target.last_column,
                removed_length = 0,
                inserted_text = " $xml_comment_close"
            ),
            xml_block_comment_edit(
                line = target.first_line,
                column = target.first_column,
                removed_length = 0,
                inserted_text = "$xml_comment_open "
            )
        )
    )
}

/** 取消注释：删掉那对定界符。定界符和同一行的内容之间紧挨着的那个空格是注释时加的，一起删。 */
private fun create_xml_unwrap_state(
    lines: List<String>,
    comment: xml_comment_range
): xml_block_comment_state {
    // `<!--` 单独成行时，它后面只剩行尾空白，不是注释加的空格，不动
    val open_line_text = lines[comment.open_line]
    val after_open = comment.open_column + xml_comment_open.length
    val open_space = if (open_line_text.getOrNull(after_open) == ' ' && has_content_from(open_line_text, after_open + 1)) {
        1
    } else {
        0
    }
    val open_edit = xml_block_comment_edit(
        line = comment.open_line,
        column = comment.open_column,
        removed_length = xml_comment_open.length + open_space,
        inserted_text = ""
    )

    val close_line = comment.close_line
    val close_column = comment.close_column
    if (close_line == null || close_column == null) {
        return xml_block_comment_state(should_uncomment = true, edits = listOf(open_edit))
    }

    // `-->` 单独成行时，它前面只剩缩进，同理不动
    val close_line_text = lines[close_line]
    val close_start = close_column - xml_comment_close.length
    val has_content_before = close_line_text.substring(0, close_start).any { char -> !char.isWhitespace() }
    val close_space = if (has_content_before && close_line_text[close_start - 1] == ' ') 1 else 0
    val close_edit = xml_block_comment_edit(
        line = close_line,
        column = close_start - close_space,
        removed_length = xml_comment_close.length + close_space,
        inserted_text = ""
    )
    return xml_block_comment_state(should_uncomment = true, edits = listOf(close_edit, open_edit))
}

/** [from] 列到行尾之间还有没有非空白字符。 */
private fun has_content_from(line_text: String, from: Int): Boolean {
    return line_text.substring(from).any { char -> !char.isWhitespace() }
}
