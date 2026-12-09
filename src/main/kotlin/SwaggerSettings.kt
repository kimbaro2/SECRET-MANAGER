package kr.co

class SwaggerSettings(
    val enabled: Boolean,
) {
    companion object {
        fun load(resource: String = "application.yaml"): SwaggerSettings {
            val text = SwaggerSettings::class.java.classLoader.getResourceAsStream(resource)?.bufferedReader()?.use { it.readText() }
                ?: throw IllegalArgumentException("$resource 이 없습니다")
            return fromYaml(text)
        }

        fun fromYaml(text: String): SwaggerSettings {
            val root = org.yaml.snakeyaml.Yaml().load<Map<String, Any>>(text) ?: return SwaggerSettings(false)
            val raw = root["swagger"] ?: return SwaggerSettings(false)
            val swagger = raw as? Map<*, *> ?: throw IllegalArgumentException("swagger 설정이 없습니다")
            return SwaggerSettings(flag(swagger, "enabled"))
        }

        private fun flag(swagger: Map<*, *>, name: String): Boolean {
            val raw = swagger[name] ?: return false
            return when (raw) {
                is Boolean -> raw
                else -> when (raw.toString().trim().lowercase()) {
                    "true" -> true
                    "false" -> false
                    else -> throw IllegalArgumentException("swagger.$name 은 true 또는 false 여야 합니다")
                }
            }
        }
    }
}
