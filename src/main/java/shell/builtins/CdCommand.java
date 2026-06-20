package shell.builtins;

import shell.core.Environment;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

public class CdCommand implements BuiltinCommand {
    @Override
    public int execute(List<String> args, InputStream in, OutputStream out, OutputStream err, Environment env) throws Exception {
        if (args.isEmpty()) {
            // "cd" with no arguments traditionally goes to HOME
            String home = env.getEnv("HOME");
            if (home == null) home = System.getProperty("user.home");
            env.setCwd(Paths.get(home));
            return 0;
        }

        String targetStr = args.get(0);
        Path targetPath;

        if (targetStr.startsWith("~")) {
            String home = env.getEnv("HOME");
            if (home == null) home = System.getProperty("user.home");
            // Replace the leading ~ with the absolute home directory path
            targetPath = Paths.get(targetStr.replaceFirst("^~", home));
        } else {
            // Paths.get or resolve automatically handles absolute paths if targetStr is absolute
            // e.g. cwd.resolve("/usr/bin") returns "/usr/bin"
            targetPath = env.getCwd().resolve(targetStr);
        }

        targetPath = targetPath.normalize();

        if (Files.isDirectory(targetPath)) {
            env.setCwd(targetPath);
            return 0;
        } else {
            String output = "cd: " + targetStr + ": No such file or directory\n";
            err.write(output.getBytes(StandardCharsets.UTF_8));
            err.flush();
            return 1;
        }
    }
}
