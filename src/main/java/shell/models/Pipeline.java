package shell.models;

import java.util.ArrayList;
import java.util.List;

public class Pipeline implements CommandNode {
    private final List<SimpleCommand> commands;
    private boolean runInBackground;

    public Pipeline() {
        this.commands = new ArrayList<>();
        this.runInBackground = false;
    }

    public void addCommand(SimpleCommand command) {
        this.commands.add(command);
    }

    public void setRunInBackground(boolean runInBackground) {
        this.runInBackground = runInBackground;
    }

    public List<SimpleCommand> getCommands() {
        return commands;
    }

    public boolean isRunInBackground() {
        return runInBackground;
    }
}
