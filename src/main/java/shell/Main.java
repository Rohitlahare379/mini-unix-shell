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

import org.jline.reader.LineReader;
import org.jline.reader.LineReaderBuilder;
import org.jline.reader.Widget;
import org.jline.reader.LineReader.Option;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;
import org.jline.reader.Reference;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

public class Main {
    private static String lastTabBuffer = null;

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

        Terminal terminal = TerminalBuilder.builder().system(true).build();
        LineReader reader = LineReaderBuilder.builder()
                .terminal(terminal)
                .option(Option.AUTO_MENU, false)
                .option(Option.AUTO_LIST, false)
                .option(Option.INSERT_TAB, false)
                .option(Option.DISABLE_EVENT_EXPANSION, true)
                .build();

        Widget tabWidget = new Widget() {
            @Override
            public boolean apply() {
                String line = reader.getBuffer().toString();
                if (line.contains(" ")) {
                    System.out.print("\007");
                    System.out.flush();
                    return true;
                }

                String word = line;
                Set<String> allCommands = new TreeSet<>();
                allCommands.addAll(registry.getBuiltinNames());

                String pathEnv = env.getEnv("PATH");
                if (pathEnv != null) {
                    String[] paths = pathEnv.split(File.pathSeparator);
                    for (String dirStr : paths) {
                        File dir = new File(dirStr);
                        if (dir.exists() && dir.isDirectory()) {
                            File[] files = dir.listFiles();
                            if (files != null) {
                                for (File f : files) {
                                    if (f.isFile() && f.canExecute()) {
                                        allCommands.add(f.getName());
                                    }
                                }
                            }
                        }
                    }
                }

                List<String> matches = new ArrayList<>();
                for (String cmd : allCommands) {
                    if (cmd.startsWith(word)) {
                        matches.add(cmd);
                    }
                }
                
                Collections.sort(matches);

                if (matches.isEmpty()) {
                    System.out.print("\007");
                    System.out.flush();
                    lastTabBuffer = null;
                } else if (matches.size() == 1) {
                    String match = matches.get(0);
                    reader.getBuffer().write(match.substring(word.length()) + " ");
                    lastTabBuffer = null;
                } else {
                    String commonPrefix = matches.get(0);
                    for (int i = 1; i < matches.size(); i++) {
                        String m = matches.get(i);
                        int j = 0;
                        while (j < commonPrefix.length() && j < m.length() && commonPrefix.charAt(j) == m.charAt(j)) {
                            j++;
                        }
                        commonPrefix = commonPrefix.substring(0, j);
                    }

                    if (commonPrefix.length() > word.length()) {
                        reader.getBuffer().write(commonPrefix.substring(word.length()));
                        lastTabBuffer = null;
                    } else {
                        if (line.equals(lastTabBuffer)) {
                            System.out.print("\r\n");
                            for (String m : matches) {
                                System.out.print(m + "  ");
                            }
                            System.out.print("\r\n");
                            reader.callWidget(LineReader.REDRAW_LINE);
                            reader.callWidget(LineReader.REDRAW_LINE);
                        } else {
                            System.out.print("\007");
                            lastTabBuffer = line;
                        }
                        System.out.flush();
                    }
                }
                return true;
            }
        };

        reader.getWidgets().put("my-tab", tabWidget);
        reader.getKeyMaps().get(LineReader.MAIN).bind(new Reference("my-tab"), "\t");

        while (true) {
            jobManager.reapJobs();

            String input;
            try {
                lastTabBuffer = null;
                input = reader.readLine("$ ");
            } catch (org.jline.reader.UserInterruptException | org.jline.reader.EndOfFileException e) {
                break;
            }

            if (input == null) break;
            if (input.trim().isEmpty()) continue;

            Lexer lexer = new Lexer(input);
            List<Token> tokens = lexer.tokenize();
            Parser parser = new Parser(tokens);
            Pipeline pipeline = parser.parse();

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
