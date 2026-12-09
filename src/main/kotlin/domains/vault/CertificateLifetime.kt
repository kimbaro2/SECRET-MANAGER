package kr.co.domains.vault

import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

object CertificateLifetime {
    fun remainingSeconds(notAfter: Instant, now: Instant): Long {
        val seconds = Duration.between(now, notAfter).seconds
        return if (seconds < 0) 0 else seconds
    }

    fun remainingDays(notAfter: Instant, now: Instant): Long =
        remainingSeconds(notAfter, now) / SECONDS_PER_DAY

    fun needsRenewal(notBefore: Instant, notAfter: Instant, now: Instant, percent: Int): Boolean {
        if (!now.isAfter(notBefore) || !now.isBefore(notAfter)) return false
        val life = ChronoUnit.MILLIS.between(notBefore, notAfter)
        if (life <= 0L) return false
        val elapsed = ChronoUnit.MILLIS.between(notBefore, now)
        return elapsed * 100 >= life * percent
    }

    private const val SECONDS_PER_DAY = 86_400L
}
