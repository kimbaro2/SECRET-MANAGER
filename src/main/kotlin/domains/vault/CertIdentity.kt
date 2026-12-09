package kr.co.domains.vault

import java.time.Instant

class CertIdentity(
    val commonName: String,
    val notBefore: Instant,
    val notAfter: Instant,
    val keyMatches: Boolean,
) {
    override fun toString(): String = "CertIdentity"
}
