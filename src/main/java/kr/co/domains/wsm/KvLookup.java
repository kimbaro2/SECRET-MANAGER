package kr.co.domains.wsm;

import tools.jackson.databind.node.ObjectNode;

public sealed interface KvLookup {
    record Found(String path, ObjectNode data) implements KvLookup {
    }

    record Invalid() implements KvLookup {
    }

    record Missing() implements KvLookup {
    }
}
