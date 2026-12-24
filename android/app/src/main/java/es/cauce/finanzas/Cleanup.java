package es.cauce.finanzas;
import android.app.job.*;
import android.content.*;
import java.io.File;
public final class Cleanup extends JobService {
    static final long WEEK=604800000L;
    static void purge(Context c){
        File[] files=c.getNoBackupFilesDir().listFiles();
        if(files!=null)for(File f:files)if(f.getName().endsWith(".extract")&&System.currentTimeMillis()-f.lastModified()>=WEEK)f.delete();
    }
    static void schedule(Context c){
        JobScheduler js=c.getSystemService(JobScheduler.class);
        if(js.getPendingJob(71)==null)js.schedule(new JobInfo.Builder(71,new ComponentName(c,Cleanup.class)).setPeriodic(21600000L).build());
    }
    public boolean onStartJob(JobParameters p){purge(this);return false;}
    public boolean onStopJob(JobParameters p){return false;}
}
