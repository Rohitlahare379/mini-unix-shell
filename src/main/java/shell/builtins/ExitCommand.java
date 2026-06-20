package shell.builtins;

import shell.core.Environment;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

public class ExitCommand implements BuiltinCommand {
    @Override
    public int execute(List<String> args, InputStream in, OutputStream out, OutputStream err, Environment env) throws Exception {
        int status = 0;
        if (!args.isEmpty()) {
            try {
                status = Integer.parseInt(args.get(0));
            } catch (NumberFormatException ignored) {}
        }
        throw new shell.core.ExitException(status);
    }
}
