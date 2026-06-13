package shell;

import shell.builtins.*;
import shell.core.Environment;
import shell.core.Executor;
import shell.core.JobManager;
import shell.core.PathResolver;
import shell.models.Pipeline;
import shell.models.Token;
import shell.parser.Lexer;
import shell.parser.Parser;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.List;

public class Main {
    public static void main(String[] args) throws Exception {
        Environment env = new Environment();
        PathResolver pathResolver = new PathResolver(env);
        JobManager jobManager = new JobManager();
        BuiltinRegistry registry = new BuiltinRegistry();

        // Register builtins
        registry.register("echo", new EchoCommand());
        registry.register("exit", new ExitCommand());
        registry.register("type", new TypeCommand(registry, pathResolver));
        registry.register("pwd", new PwdCommand());
        registry.register("cd", new CdCommand());
        registry.register("jobs", new JobsCommand(jobManager));

        Executor executor = new Executor(registry, pathResolver, env, jobManager);
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));

        while (true) {
            // Reap background jobs
            jobManager.reapJobs();

            System.out.print("$ ");
            String input = reader.readLine();
            
            if (input == null) {
                break;
            }

            if (input.trim().isEmpty()) {
                continue;
            }

            // 1. Lexical Analysis
            Lexer lexer = new Lexer(input);
            List<Token> tokens = lexer.tokenize();

            // 2. Parsing
            Parser parser = new Parser(tokens);
            Pipeline pipeline = parser.parse();

            // 3. Execution
            try {
                executor.execute(pipeline);
            } catch (shell.core.ExitException e) {
                System.exit(e.getStatus());
            } catch (Exception e) {
                System.err.println("Execution error: " + e.getMessage());
            }
        }
    }
}
