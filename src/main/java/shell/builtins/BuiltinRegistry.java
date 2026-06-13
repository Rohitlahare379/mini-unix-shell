package shell.builtins;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public class BuiltinRegistry {
    private final Map<String, BuiltinCommand> builtins = new HashMap<>();

    public void register(String name, BuiltinCommand command) {
        builtins.put(name, command);
    }

    public BuiltinCommand get(String name) {
        return builtins.get(name);
    }

    public boolean isBuiltin(String name) {
        return builtins.containsKey(name);
    }

    public Set<String> getBuiltinNames() {
        return builtins.keySet();
    }
}
