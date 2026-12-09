package kr.co.domains.wsm

fun interface SshBoard {
    fun cached(target: String): SshSign
}
