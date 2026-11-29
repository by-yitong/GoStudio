package com.jmwl.gostudio.ui.dialogs.main

import com.jmwl.gostudio.pluginruntime.form_field_def
import com.jmwl.gostudio.pluginruntime.template_form_rules

/** 计算模板字段当前生效值：用户改过或无 auto 规则时用已存值（缺省取 default），否则按 auto 规则实时求值。 */
internal fun form_field_state(
    field: form_field_def,
    edited: Boolean,
    stored: String?,
    default: String,
    value_of: (String) -> String?
): String {
    val rule = field.auto
    if (rule == null || edited) return stored ?: default
    return template_form_rules.evaluate(rule, value_of)
}
