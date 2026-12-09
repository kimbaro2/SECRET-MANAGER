package kr.co.domains.wsm;

public sealed interface SshSign {
    record Signed(String privateKey, String signedKey) implements SshSign {
    }

    record Invalid() implements SshSign {
    }

    record Forbidden() implements SshSign {
    }

    record Failed() implements SshSign {
    }
}
