package shell.builtins;

import shell.core.Environment;
import shell.core.PathResolver;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

public class TypeCommand implements BuiltinCommand {
    private final BuiltinRegistry registry;
    private final PathResolver pathResolver;

    public TypeCommand(BuiltinRegistry registry, PathResolver pathResolver) {
        this.registry = registry;
        this.pathResolver = pathResolver;
    }

    @Override
    public int execute(List<String> args, InputStream in, OutputStream out, OutputStream err, Environment env) throws Exception {
        if (args.isEmpty()) {
            return 0;
        }

        int exitCode = 0;
        for (String arg : args) {
            if (registry.isBuiltin(arg)) {
                String output = arg + " is a shell builtin\n";
                out.write(output.getBytes(StandardCharsets.UTF_8));
            } else {
                Path resolvedPath = pathResolver.resolve(arg);
                if (resolvedPath != null) {
                    String output = arg + " is " + resolvedPath.toString() + "\n";
                    out.write(output.getBytes(StandardCharsets.UTF_8));
                } else {
                    String output = arg + ": not found\n";
                    err.write(output.getBytes(StandardCharsets.UTF_8));
                    exitCode = 1;
                }
            }
        }
        out.flush();
        err.flush();
        return exitCode;
    }
}
