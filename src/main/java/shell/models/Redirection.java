package shell.models;

public class Redirection {
    public enum Type {
        STDOUT,
        STDERR,
        STDOUT_APPEND,
        STDERR_APPEND
    }

    private final Type type;
    private final String target;

    public Redirection(Type type, String target) {
        this.type = type;
        this.target = target;
    }

    public Type getType() {
        return type;
    }

    public String getTarget() {
        return target;
    }
}
