package com.gostudio.ai.ui

import com.google.common.truth.Truth.assertThat
import com.gostudio.ai.ai_provider
import com.gostudio.ai.provider_instance
import org.junit.Test

class ai_model_selector_test {

    private fun instance(id: String, ready: Boolean = true): provider_instance = provider_instance(
        id = id,
        label = id,
        provider = if (ready) ai_provider.ZHIPU else ai_provider.CUSTOM,
        base_url = if (ready) ai_provider.ZHIPU.base_url else "",
        model = if (ready) ai_provider.ZHIPU.default_model else "",
        api_key = if (ready) "sk-test-key" else ""
    )

    @Test
    fun `打开时读到相同列表_沿用旧列表并弹面板`() {
        val cached = listOf(instance("a"))
        val decision = ai_model_selector_refresh_decision(cached, listOf(instance("a")))

        assertThat(decision.instances).isSameInstanceAs(cached)
        assertThat(decision.open_sheet).isTrue()
    }

    @Test
    fun `设置页新增实例后_打开时换用最新列表并弹面板`() {
        val cached = listOf(instance("a"))
        val latest = listOf(instance("a"), instance("b"))

        val decision = ai_model_selector_refresh_decision(cached, latest)

        assertThat(decision.instances).isSameInstanceAs(latest)
        assertThat(decision.instances).hasSize(2)
        assertThat(decision.open_sheet).isTrue()
    }

    @Test
    fun `设置页删除全部实例后_打开时不弹面板_引导去设置页`() {
        val decision = ai_model_selector_refresh_decision(listOf(instance("a")), emptyList())

        assertThat(decision.instances).isEmpty()
        assertThat(decision.open_sheet).isFalse()
    }

    @Test
    fun `实例被改成未配置完整_打开时按最新列表判定不弹面板`() {
        val cached = listOf(instance("a"))
        val latest = listOf(instance("a", ready = false))

        val decision = ai_model_selector_refresh_decision(cached, latest)

        assertThat(decision.instances).isSameInstanceAs(latest)
        assertThat(decision.open_sheet).isFalse()
    }
}
