package shell.core;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public class JobManager {
    private final List<Job> jobs = new ArrayList<>();
    private int nextJobId = 1;

    public synchronized Job createJob(Process process, String commandString) {
        Job job = new Job(nextJobId++, process, commandString);
        jobs.add(job);
        return job;
    }

    public synchronized List<Job> getActiveJobs() {
        return new ArrayList<>(jobs);
    }

    public synchronized void reapJobs() {
        Iterator<Job> it = jobs.iterator();
        while (it.hasNext()) {
            Job job = it.next();
            if (!job.isAlive()) {
                System.out.println("[" + job.getId() + "]+  Done                    " + job.getCommandString());
                it.remove();
                if (jobs.isEmpty()) {
                    nextJobId = 1; // Reset counter when all jobs finish
                }
            }
        }
    }
}
