package shell.builtins;

import shell.core.Environment;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

public interface BuiltinCommand {
    /**
     * Executes the built-in command.
     *
     * @param args The arguments to the command (does not include the command name itself).
     * @param in   The standard input stream for the command.
     * @param out  The standard output stream for the command.
     * @param err  The standard error stream for the command.
     * @param env  The shell environment.
     * @return The exit status (0 for success).
     * @throws Exception If an error occurs during execution.
     */
    int execute(List<String> args, InputStream in, OutputStream out, OutputStream err, Environment env) throws Exception;
}
