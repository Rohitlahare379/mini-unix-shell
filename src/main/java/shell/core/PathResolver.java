package shell.core;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class PathResolver {
    private final Environment env;

    public PathResolver(Environment env) {
        this.env = env;
    }

    /**
     * Resolves a command name to an absolute path.
     * Returns null if not found.
     */
    public Path resolve(String command) {
        // If it's already an absolute or relative path that contains a separator
        if (command.contains(File.separator)) {
            Path p = env.getCwd().resolve(command).normalize();
            if (Files.isExecutable(p) && !Files.isDirectory(p)) {
                return p;
            }
            return null; // For commands like ./script.sh that don't exist
        }

        // Search in PATH
        String pathVar = env.getEnv("PATH");
        if (pathVar == null || pathVar.isEmpty()) {
            return null;
        }

        String[] paths = pathVar.split(File.pathSeparator);
        for (String p : paths) {
            Path dir = Paths.get(p);
            Path exe = dir.resolve(command);
            if (Files.isExecutable(exe) && !Files.isDirectory(exe)) {
                return exe;
            }
        }

        return null;
    }
}
