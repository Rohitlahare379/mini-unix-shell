package shell.builtins;

import shell.core.Environment;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class EchoCommand implements BuiltinCommand {
    @Override
    public int execute(List<String> args, InputStream in, OutputStream out, OutputStream err, Environment env) throws Exception {
        String output = String.join(" ", args) + "\n";
        out.write(output.getBytes(StandardCharsets.UTF_8));
        out.flush();
        return 0;
    }
}
