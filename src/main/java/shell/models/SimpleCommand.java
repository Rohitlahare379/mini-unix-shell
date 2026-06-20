package shell.models;

import java.util.ArrayList;
import java.util.List;

public class SimpleCommand implements CommandNode {
    private final String commandName;
    private final List<String> arguments;
    private final List<Redirection> redirections;

    public SimpleCommand(String commandName) {
        this.commandName = commandName;
        this.arguments = new ArrayList<>();
        this.redirections = new ArrayList<>();
    }

    public void addArgument(String arg) {
        this.arguments.add(arg);
    }

    public void addRedirection(Redirection redirection) {
        this.redirections.add(redirection);
    }

    public String getCommandName() {
        return commandName;
    }

    public List<String> getArguments() {
        return arguments;
    }

    public List<Redirection> getRedirections() {
        return redirections;
    }
}
