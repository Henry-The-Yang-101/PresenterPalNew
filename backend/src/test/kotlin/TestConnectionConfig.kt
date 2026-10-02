package com.presenterpal

import com.presenterpal.connection.ConnectionConfig
import io.ktor.server.config.yaml.YamlConfig
import io.ktor.server.config.MapApplicationConfig

fun testConnectionConfig(overrides: Map<String, String> = emptyMap()): ConnectionConfig {
    val yaml = requireNotNull(YamlConfig("application.yaml"))
    if (overrides.isEmpty()) return ConnectionConfig.from(yaml)
    val config = MapApplicationConfig(*yaml.keys().filter { it.startsWith("presenterpal.connection.") }
        .map { it to yaml.property(it).getString() }.toTypedArray())
    overrides.forEach { (key, value) -> config.put("presenterpal.connection.$key", value) }
    return ConnectionConfig.from(config)
}
