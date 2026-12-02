package com.jmwl.gostudio.ui.screens.editor

import androidx.compose.ui.graphics.luminance
import com.google.common.truth.Truth.assertThat
import com.jmwl.gostudio.ui.theme.dark_app_colors
import com.jmwl.gostudio.ui.theme.light_app_colors
import org.junit.Test

class editor_log_dock_test {

    private val collapsed = 100f
    private val margin = 40f
    private val area = 1600f

    @Test
    fun `three levels are the bar, the middle and everything but a small top margin`() {
        assertThat(editor_log_dock_height(editor_log_dock_level.COLLAPSED, area, collapsed, margin)).isEqualTo(100f)
        assertThat(editor_log_dock_height(editor_log_dock_level.HALF, area, collapsed, margin)).isEqualTo(830f)
        assertThat(editor_log_dock_height(editor_log_dock_level.EXPANDED, area, collapsed, margin)).isEqualTo(1560f)
        assertThat(editor_log_dock_height(editor_log_dock_level.EXPANDED, 120f, collapsed, margin)).isEqualTo(100f)
        assertThat(editor_log_dock_height(editor_log_dock_level.HALF, 0f, collapsed, margin)).isEqualTo(100f)
    }

    @Test
    fun `dragging snaps to the level whose height is closest`() {
        fun level(height: Float) = editor_log_dock_level_for(height, area, collapsed, margin)

        assertThat(level(100f)).isEqualTo(editor_log_dock_level.COLLAPSED)
        assertThat(level(300f)).isEqualTo(editor_log_dock_level.COLLAPSED)
        assertThat(level(500f)).isEqualTo(editor_log_dock_level.HALF)
        assertThat(level(830f)).isEqualTo(editor_log_dock_level.HALF)
        assertThat(level(1300f)).isEqualTo(editor_log_dock_level.EXPANDED)
        assertThat(level(1560f)).isEqualTo(editor_log_dock_level.EXPANDED)
    }

    @Test
    fun `a drag of a quarter of the area moves one level up or down`() {
        val half = editor_log_dock_height(editor_log_dock_level.HALF, area, collapsed, margin)

        fun dragged(start: editor_log_dock_level, distance: Float) = editor_log_dock_level_for(
            editor_log_dock_height(start, area, collapsed, margin) - distance,
            area,
            collapsed,
            margin
        )

        assertThat(dragged(editor_log_dock_level.COLLAPSED, -area / 4)).isEqualTo(editor_log_dock_level.HALF)
        assertThat(dragged(editor_log_dock_level.HALF, -area / 4)).isEqualTo(editor_log_dock_level.EXPANDED)
        assertThat(dragged(editor_log_dock_level.HALF, area / 4)).isEqualTo(editor_log_dock_level.COLLAPSED)
        assertThat(dragged(editor_log_dock_level.EXPANDED, area / 4)).isEqualTo(editor_log_dock_level.HALF)
        assertThat(dragged(editor_log_dock_level.HALF, 0f)).isEqualTo(editor_log_dock_level.HALF)
        assertThat(dragged(editor_log_dock_level.COLLAPSED, 20f)).isEqualTo(editor_log_dock_level.COLLAPSED)
        assertThat(half).isEqualTo(830f)
    }

    @Test
    fun `revealing opens a collapsed dock to half and never shrinks one the user enlarged`() {
        val state = editor_output_panel_state()

        assertThat(state.dock_level).isEqualTo(editor_log_dock_level.COLLAPSED)
        state.reveal(editor_output_tab.Log.key)
        assertThat(state.dock_level).isEqualTo(editor_log_dock_level.HALF)
        assertThat(state.selected_tab).isEqualTo(editor_output_tab.Log.key)

        state.dock_level = editor_log_dock_level.EXPANDED
        state.reveal(editor_output_tab.Output.key)
        assertThat(state.dock_level).isEqualTo(editor_log_dock_level.EXPANDED)
        assertThat(state.selected_tab).isEqualTo(editor_output_tab.Output.key)

        state.collapse()
        assertThat(state.dock_level).isEqualTo(editor_log_dock_level.COLLAPSED)
    }

    @Test
    fun `a new plugin task starts with an empty output tab and leaves the ide log alone`() {
        val state = editor_output_panel_state()
        state.append_output("previous run")
        state.append_log("gopls: ready")
        state.selected_tab = editor_output_tab.Log.key
        state.collapse()

        state.task_started()

        assertThat(state.output_lines).isEmpty()
        assertThat(state.log_lines.single().text).endsWith("gopls: ready")
        assertThat(state.selected_tab).isEqualTo(editor_output_tab.Output.key)
        assertThat(state.dock_level).isEqualTo(editor_log_dock_level.HALF)
    }

    @Test
    fun `the dock surface is opaque and visibly darker than the editor in both themes`() {
        listOf(dark_app_colors, light_app_colors).forEach { colors ->
            val surface = editor_log_dock_surface_color(colors)

            assertThat(surface.alpha).isEqualTo(1f)
            assertThat(surface.luminance()).isLessThan(colors.editor_bg.luminance())
        }
    }

    @Test
    fun `the problems tab has a title but nothing to copy or clear`() {
        val state = editor_output_panel_state()
        state.append_output("构建完成")
        state.selected_tab = editor_log_dock_tab_problems

        assertThat(state.selected_tab_title()).isEqualTo("问题")
        assertThat(state.selected_tab_text()).isEmpty()
        state.clear_selected_tab()
        assertThat(state.output_lines.single().text).isEqualTo("构建完成")

        state.selected_tab = editor_output_tab.Output.key
        assertThat(state.selected_tab_title()).isEqualTo("输出")
        assertThat(state.selected_tab_text()).isEqualTo("构建完成")
    }

    @Test
    fun `each tab counts only its own errors and the collapsed bar shows the total`() {
        val state = editor_output_panel_state()
        state.append_output("undefined: fmt", editor_output_line_level.ERROR)
        state.append_output("构建完成", editor_output_line_level.SUCCESS)
        state.append_log("gopls: crashed", editor_output_line_level.ERROR)

        assertThat(state.error_count_of(editor_output_tab.Output.key)).isEqualTo(1)
        assertThat(state.error_count_of(editor_output_tab.Log.key)).isEqualTo(1)
        assertThat(state.error_count_of(editor_log_dock_tab_problems)).isEqualTo(0)
        assertThat(state.error_count()).isEqualTo(2)

        state.selected_tab = editor_output_tab.Output.key
        state.clear_selected_tab()
        assertThat(state.error_count_of(editor_output_tab.Output.key)).isEqualTo(0)
        assertThat(state.error_count_of(editor_output_tab.Log.key)).isEqualTo(1)
    }

    @Test
    fun `编译结束后不再显示正在编译`() {
        val state = editor_compile_dialog_state()
        state.show()
        state.append("正在编译... 目标平台 linux/arm64", editor_output_line_level.INFO)
        state.append("# command-line-arguments", editor_output_line_level.NORMAL)

        state.finish()

        assertThat(state.running).isFalse()
        assertThat(state.lines.map { it.text }).containsExactly("目标平台 linux/arm64", "# command-line-arguments").inOrder()
        assertThat(state.lines.map { it.level }).containsExactly(editor_output_line_level.INFO, editor_output_line_level.NORMAL)
    }
}
