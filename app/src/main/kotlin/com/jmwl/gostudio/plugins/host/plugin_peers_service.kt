package com.jmwl.gostudio.plugins.host

import com.jmwl.gostudio.pluginapi.PeerPlugin
import com.jmwl.gostudio.pluginapi.Peers
import com.jmwl.gostudio.plugins.plugin_instance
import com.jmwl.gostudio.plugins.plugin_manager

internal class plugin_peers_service(private val self_id: String) : Peers {

    override val installed: List<PeerPlugin>
        get() = peer_plugins_of(plugin_manager.all(), self_id)
}

/** 从插件实例列表筛出已启用、兼容且不含自己的对等插件,转成插件 API 的 PeerPlugin 列表。 */
internal fun peer_plugins_of(instances: List<plugin_instance>, self_id: String): List<PeerPlugin> =
    instances
        .filter { it.enabled && it.compatible && it.id != self_id }
        .map { instance ->
            PeerPlugin(
                id = instance.id,
                name = instance.manifest.name,
                version = instance.manifest.version,
                dir = instance.dir,
                skillsDir = instance.skill_dir()
            )
        }
