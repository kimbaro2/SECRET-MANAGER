package kr.co.domains.wsm;

public final class KvPath {
    private KvPath() {
    }

    public static boolean valid(String value) {
        String path = value.trim();
        return path.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}") && !path.contains("..");
    }
}
