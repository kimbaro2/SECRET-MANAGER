package kr.co.domains.wsm

object KvPath {
    fun valid(value: String): Boolean {
        val path = value.trim()
        return path.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")) && ".." !in path
    }
}
