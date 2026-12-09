package kr.co.domains.wsm;

import java.util.List;

public sealed interface KvListResult {
    record Listed(List<String> paths) implements KvListResult {
    }

    record Forbidden() implements KvListResult {
    }

    record Failed() implements KvListResult {
    }
}
