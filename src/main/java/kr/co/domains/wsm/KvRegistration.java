package kr.co.domains.wsm;

public sealed interface KvRegistration {
    record Stored(String path) implements KvRegistration {
    }

    record Invalid() implements KvRegistration {
    }

    record Missing() implements KvRegistration {
    }

    record Failed() implements KvRegistration {
    }
}
