package shell.builtins;

import shell.core.Environment;
import shell.core.Job;
import shell.core.JobManager;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class JobsCommand implements BuiltinCommand {
    private final JobManager jobManager;

    public JobsCommand(JobManager jobManager) {
        this.jobManager = jobManager;
    }

    @Override
    public int execute(List<String> args, InputStream in, OutputStream out, OutputStream err, Environment env) throws Exception {
        List<Job> activeJobs = jobManager.getActiveJobs();
        for (Job job : activeJobs) {
            String status = job.isAlive() ? "Running" : "Done";
            String output = "[" + job.getId() + "] + " + status + " " + job.getCommandString() + "\n";
            out.write(output.getBytes(StandardCharsets.UTF_8));
        }
        out.flush();
        return 0;
    }
}
