package com.jmwl.gostudio.pluginruntime.fixtures.ambshared.common

class amb_boom {
    fun explode(): Nothing = throw IllegalStateException("共享类爆炸")
}
