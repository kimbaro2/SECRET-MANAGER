package kr.co.domains.wsm;

public sealed interface TokenIssue {
    record Issued(String token) implements TokenIssue {
    }

    record Blank() implements TokenIssue {
    }

    record Unregistered() implements TokenIssue {
    }
}
