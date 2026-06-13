package shell.core;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

public class Environment {
    private Path cwd;
    private final Map<String, String> envVars;

    public Environment() {
        // Initialize CWD to the Java process's starting directory
        this.cwd = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
        this.envVars = new HashMap<>(System.getenv());
    }

    public Path getCwd() {
        return cwd;
    }

    public void setCwd(Path cwd) {
        this.cwd = cwd.toAbsolutePath().normalize();
    }

    @Override
    public Environment clone() {
        Environment copy = new Environment();
        copy.cwd = this.cwd;
        copy.envVars.clear();
        copy.envVars.putAll(this.envVars);
        return copy;
    }

    public String getEnv(String name) {
        return envVars.get(name);
    }

    public void setEnv(String name, String value) {
        envVars.put(name, value);
    }

    public Map<String, String> getAllEnvVars() {
        return envVars;
    }
}
