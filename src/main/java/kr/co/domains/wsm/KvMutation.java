package kr.co.domains.wsm;

public sealed interface KvMutation {
    record Changed(String path) implements KvMutation {
    }

    record Invalid() implements KvMutation {
    }

    record Missing() implements KvMutation {
    }

    record Forbidden() implements KvMutation {
    }

    record Conflict() implements KvMutation {
    }

    record Failed() implements KvMutation {
    }
}
