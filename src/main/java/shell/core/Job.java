package shell.core;

public class Job {
    private final int id;
    private final Process process;
    private final String commandString;

    public Job(int id, Process process, String commandString) {
        this.id = id;
        this.process = process;
        this.commandString = commandString;
    }

    public int getId() {
        return id;
    }

    public Process getProcess() {
        return process;
    }

    public String getCommandString() {
        return commandString;
    }

    public boolean isAlive() {
        return process != null && process.isAlive();
    }
}
