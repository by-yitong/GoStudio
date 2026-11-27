package com.jmwl.gostudio.pluginruntime

import com.google.common.truth.Truth.assertThat
import org.json.JSONObject
import org.junit.Test

private const val VERSION_OK = "1.0.0"

class plugin_manifest_validator_test {

    @Test
    fun `合法清单返回空原因列表`() {
        val json = base_json_with_extra(
            JSONObject(
                """
                {
                  "menus": [ { "location": "editor.more", "command": "build" } ],
                  "projectKinds": [ { "id": "demo", "title": "Demo", "template": "tpl-demo",
                                     "actions": { "run": "build" } } ],
                  "settingsPages": [ { "id": "settings", "title": "设置", "view": "dashboard" } ]
                }
                """.trimIndent()
            )
        )
        val reasons = validate(json, all_template_ids = setOf("tpl-demo", "go"))
        assertThat(reasons).isEmpty()
    }

    @Test
    fun `缺少 api 返回一条明确原因`() {
        val reasons = validate(base_json_without("api"))
        assertThat(reasons).hasSize(1)
        assertThat(reasons.single()).contains("api")
    }

    @Test
    fun `缺少 entry 返回一条明确原因`() {
        val reasons = validate(base_json_without("entry"))
        assertThat(reasons).hasSize(1)
        assertThat(reasons.single()).contains("entry")
    }

    @Test
    fun `api 高于宿主等级返回需要更新 App 的原因`() {
        val reasons = validate(base_json_with_extra(api = com.jmwl.gostudio.pluginapi.PluginApi.LEVEL + 1))
        assertThat(reasons.any { it.contains("更新 App") }).isTrue()
    }

    @Test
    fun `菜单引用不存在的命令返回原因`() {
        val reasons = validate(
            base_json_with_extra(JSONObject("""{"menus": [ { "location": "editor.more", "command": "ghost" } ]}"""))
        )
        assertThat(reasons.single()).contains("命令「ghost」")
    }

    @Test
    fun `项目类型引用不存在的命令返回原因`() {
        val reasons = validate(
            base_json_with_extra(
                JSONObject("""{"projectKinds": [ { "id": "demo", "title": "Demo", "actions": { "run": "ghost" } } ]}""")
            )
        )
        assertThat(reasons.single()).contains("动作「run」引用了不存在的命令「ghost」")
    }

    @Test
    fun `项目类型引用不存在的模板返回原因`() {
        val reasons = validate(
            base_json_with_extra(
                JSONObject("""{"projectKinds": [ { "id": "demo", "title": "Demo", "template": "no-such-template" } ]}""")
            ),
            all_template_ids = emptySet()
        )
        assertThat(reasons.single()).contains("模板「no-such-template」不存在")
    }

    @Test
    fun `设置页引用不存在的视图返回原因`() {
        val reasons = validate(
            base_json_with_extra(
                JSONObject("""{"settingsPages": [ { "id": "settings", "title": "设置", "view": "ghost" } ]}""")
            )
        )
        assertThat(reasons.single()).contains("视图「ghost」")
    }

    @Test
    fun `版本号不是语义化版本返回原因`() {
        val reasons = validate(base_json_with_extra(version = "1.0"))
        assertThat(reasons.single()).contains("语义化版本")
    }

    @Test
    fun `未知的视图 container 返回带位置的原因`() {
        val reasons = validate(
            base_json_with_extra(
                JSONObject("""{"views": [ { "id": "dashboard", "title": "看板", "container": "floating" } ]}""")
            )
        )
        assertThat(reasons.single()).contains("视图「dashboard」的 container「floating」无法识别")
    }

    @Test
    fun `actions 里有五个动作之外的键返回带位置的原因`() {
        val reasons = validate(
            base_json_with_extra(
                JSONObject("""{"projectKinds": [ { "id": "demo", "title": "Demo", "actions": { "deploy": "build" } } ]}""")
            )
        )
        assertThat(reasons.single()).contains("项目类型「demo」的 actions 里有无法识别的动作「deploy」")
    }

    @Test
    fun `delete 配方缺少 target 返回带位置的原因`() {
        val install_reasons = validate(
            base_json_with_extra(
                JSONObject("""{"toolchains": [ { "id": "node", "name": "Node", "install": { "type": "delete", "target": "" } } ]}""")
            )
        )
        assertThat(install_reasons.single()).contains("工具链「node」的 install 配方缺少 target")

        val uninstall_reasons = validate(
            base_json_with_extra(
                JSONObject("""{"toolchains": [ { "id": "node", "name": "Node", "uninstall": { "type": "delete" } } ]}""")
            )
        )
        assertThat(uninstall_reasons.single()).contains("工具链「node」的 uninstall 配方缺少 target")
    }

    @Test
    fun `id 是保留名 builtin 返回原因`() {
        val reasons = validate(base_json_with_extra(id = "builtin"))
        assertThat(reasons.any { it.contains("保留名") }).isTrue()
        assertThat(reasons.any { it.contains("点分小写") }).isTrue()
    }

    @Test
    fun `id 不是点分小写返回原因`() {
        assertThat(validate(base_json_with_extra(id = "demo")).single()).contains("点分小写")
        assertThat(validate(base_json_with_extra(id = "Com.Example")).single()).contains("点分小写")
        assertThat(validate(base_json_with_extra(id = "nodot")).single()).contains("点分小写")
        assertThat(validate(base_json_with_extra(id = "com.example.go-skills"))).isEmpty()
    }

    @Test
    fun `api 不是正数返回原因`() {
        assertThat(validate(base_json(api = 0).toString()).single()).contains("api 应为正整数")
        assertThat(validate(base_json(api = -1).toString()).single()).contains("api 应为正整数")
    }

    @Test
    fun `同一插件内重复 id 返回原因`() {
        val reasons = validate(
            base_json_with_extra(
                JSONObject(
                    """
                    {
                      "commands": [
                        { "id": "build", "title": "构建", "icon": "Build" },
                        { "id": "build", "title": "再构建", "icon": "Build" }
                      ],
                      "views": [ { "id": "dashboard", "title": "看板" }, { "id": "dashboard", "title": "再看板" } ],
                      "tools": [ { "id": "t", "name": "工具", "description": "" }, { "id": "t", "name": "工具2", "description": "" } ],
                      "toolchains": [
                        { "id": "node", "name": "Node", "category": "development" },
                        { "id": "node", "name": "Node2", "category": "development" }
                      ]
                    }
                    """.trimIndent()
                )
            )
        )
        assertThat(reasons.any { it.contains("命令 id「build」重复") }).isTrue()
        assertThat(reasons.any { it.contains("视图 id「dashboard」重复") }).isTrue()
        assertThat(reasons.any { it.contains("工具 id「t」重复") }).isTrue()
        assertThat(reasons.any { it.contains("工具链 id「node」重复") }).isTrue()
    }

    @Test
    fun `工具 timeoutMs 不为正数返回原因`() {
        val reasons = validate(
            base_json_with_extra(
                JSONObject("""{"tools": [ { "id": "slow", "name": "慢", "description": "", "timeoutMs": 0 } ]}""")
            )
        )
        assertThat(reasons.single()).contains("timeoutMs 应大于 0")
    }

    @Test
    fun `未知的菜单 location 返回原因`() {
        val reasons = validate(
            base_json_with_extra(
                JSONObject("""{"menus": [ { "location": "sidebar", "command": "build" } ]}""")
            )
        )
        assertThat(reasons.single()).contains("location「sidebar」无法识别")
    }

    @Test
    fun `未知的工具链 category 返回原因`() {
        val reasons = validate(
            base_json_with_extra(
                JSONObject("""{"toolchains": [ { "id": "node", "name": "Node", "category": "runtime" } ]}""")
            )
        )
        assertThat(reasons.single()).contains("category「runtime」无法识别")
    }

    @Test
    fun `未知的设置项 type 与 scope 返回原因`() {
        val type_reasons = validate(
            base_json_with_extra(
                JSONObject("""{"configuration": [ { "key": "autoFormat", "title": "自动格式化", "type": "switch", "scope": "plugin" } ]}""")
            )
        )
        assertThat(type_reasons.single()).contains("type「switch」无法识别")

        val scope_reasons = validate(
            base_json_with_extra(
                JSONObject("""{"configuration": [ { "key": "autoFormat", "title": "自动格式化", "type": "boolean", "scope": "global" } ]}""")
            )
        )
        assertThat(scope_reasons.single()).contains("scope「global」无法识别")
    }

    @Test
    fun `未知的表单字段 type 返回原因`() {
        val reasons = validate(
            base_json_with_extra(
                JSONObject("""{"tools": [ { "id": "t", "name": "工具", "description": "", "fields": [ { "id": "f", "title": "字段", "type": "slider" } ] } ]}""")
            )
        )
        assertThat(reasons.single()).contains("type「slider」无法识别")
    }

    @Test
    fun `表单字段的 pattern 不是合法正则返回原因`() {
        val reasons = validate(
            base_json_with_extra(
                JSONObject("""{"tools": [ { "id": "t", "name": "工具", "description": "", "fields": [ { "id": "f", "title": "字段", "type": "text", "pattern": "[a-" } ] } ]}""")
            )
        )
        assertThat(reasons.single()).contains("不是合法正则")
    }

    @Test
    fun `detect 没有二选一返回原因`() {
        val both = validate(
            base_json_with_extra(
                JSONObject("""{"toolchains": [ { "id": "node", "name": "Node", "category": "development", "detect": { "file": "/usr/bin/node", "command": ["node"] } } ]}""")
            )
        )
        assertThat(both.single()).contains("二选一")

        val neither = validate(
            base_json_with_extra(
                JSONObject("""{"toolchains": [ { "id": "node", "name": "Node", "category": "development", "detect": {} } ]}""")
            )
        )
        assertThat(neither.single()).contains("二选一")
    }

    @Test
    fun `apk 配方的包名不合法返回原因`() {
        val reasons = validate(
            base_json_with_extra(
                JSONObject("""{"toolchains": [ { "id": "bad", "name": "Bad", "category": "development", "install": { "type": "apk", "packages": ["go", "rm -rf /home"] } } ]}""")
            )
        )
        assertThat(reasons.single()).contains("包名「rm -rf /home」不是合法的 apk 包名")
    }

    private fun base_json(api: Int = 1, id: String = "com.example.demo"): JSONObject {
        val json = JSONObject()
        json.put("id", id)
        json.put("name", "示例插件")
        json.put("version", VERSION_OK)
        json.put("api", api)
        json.put("entry", "com.example.demo.Plugin")
        json.put("commands", org.json.JSONArray("""[{"id":"build","title":"构建","icon":"Build"}]"""))
        json.put("views", org.json.JSONArray("""[{"id":"dashboard","title":"看板"}]"""))
        return json
    }

    private fun base_json_with_extra(
        extra: JSONObject = JSONObject(),
        version: String = VERSION_OK,
        api: Int = 1,
        id: String = "com.example.demo",
    ): String {
        val json = base_json(api, id)
        json.put("version", version)
        for (key in extra.keys()) json.put(key, extra.get(key))
        return json.toString()
    }

    private fun base_json_without(key: String): String {
        val json = base_json()
        json.remove(key)
        return json.toString()
    }

    private fun validate(json: String, all_template_ids: Set<String> = setOf("tpl-demo", "go")): List<String> {
        val manifest = plugin_manifest_parser.parse(json)
        return plugin_manifest_validator.validate(manifest, all_template_ids)
    }
}
