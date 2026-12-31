package net.minecraft.resources;

import java.util.Objects;

public final class Identifier {
    private final String namespace;
    private final String path;

    private Identifier(String namespace, String path) {
        this.namespace = namespace;
        this.path = path;
    }

    public static Identifier fromNamespaceAndPath(String namespace, String path) {
        return new Identifier(namespace, path);
    }

    public static Identifier tryBuild(String namespace, String path) {
        if (namespace == null || path == null || namespace.isEmpty() || path.isEmpty()) {
            return null;
        }
        for (int i = 0; i < namespace.length(); i++) {
            char c = namespace.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.')) {
                return null;
            }
        }
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.' || c == '/')) {
                return null;
            }
        }
        return new Identifier(namespace, path);
    }

    public String getNamespace() { return this.namespace; }
    public String getPath() { return this.path; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Identifier that)) return false;
        return Objects.equals(this.namespace, that.namespace) && Objects.equals(this.path, that.path);
    }

    @Override
    public int hashCode() { return Objects.hash(this.namespace, this.path); }

    @Override
    public String toString() { return this.namespace + ":" + this.path; }
}
