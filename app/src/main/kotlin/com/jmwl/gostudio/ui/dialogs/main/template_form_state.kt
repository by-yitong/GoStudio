package com.jmwl.gostudio.ui.dialogs.main

import com.jmwl.gostudio.pluginruntime.form_field_def
import com.jmwl.gostudio.pluginruntime.template_form_rules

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
