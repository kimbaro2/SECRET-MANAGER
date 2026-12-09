package kr.co

import com.auth0.jwt.JWT
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.util.*
import kr.co.domains.adapter.Adapter
import kr.co.domains.wsm.ClientDirectory
import kr.co.domains.wsm.JwtTokens
import kr.co.domains.wsm.KvBoard
import kr.co.domains.wsm.SigningKey
import kr.co.domains.wsm.SshCatalog
import kr.co.domains.wsm.SshBoard
import kr.co.domains.wsm.SshSign
import kr.co.domains.wsm.Wsm

val SigningKeyAttribute = AttributeKey<SigningKey>("wsm.signingKey")
val KvBoardAttribute = AttributeKey<KvBoard>("wsm.kvBoard")
val SshBoardAttribute = AttributeKey<SshBoard>("wsm.sshBoard")
val SshCatalogAttribute = AttributeKey<SshCatalog>("wsm.sshCatalog")
val WsmAttribute = AttributeKey<Wsm>("wsm.service")

fun Application.configureSecurity() {
    val signingKey = SigningKey()
    val tokens = JwtTokens(signingKey)
    val board = if (attributes.contains(KvBoardAttribute)) attributes[KvBoardAttribute] else Adapter()
    val ssh = if (attributes.contains(SshBoardAttribute)) {
        attributes[SshBoardAttribute]
    } else {
        SshBoard { SshSign.Failed }
    }
    val catalog = if (attributes.contains(SshCatalogAttribute)) attributes[SshCatalogAttribute] else SshCatalog(emptyList())
    attributes.put(SigningKeyAttribute, signingKey)
    attributes.put(WsmAttribute, Wsm(ClientDirectory(), tokens, board, ssh, catalog))
    authentication {
        jwt {
            realm = "wsm"
            verifier(
                JWT.require(signingKey.algorithm())
                    .withAudience(JwtTokens.AUDIENCE)
                    .withIssuer(JwtTokens.ISSUER)
                    .build()
            )
            validate { credential ->
                val clientId = credential.payload.subject
                if (clientId.isNullOrBlank()) null else JWTPrincipal(credential.payload)
            }
        }
    }
}
