package app.waylog.tracker;

import android.app.job.*;
import android.content.*;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.*;
import java.util.function.BooleanSupplier;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class ArchiveJob extends JobService {
    static final int BACKUP=72, GITHUB=73;
    static final String TREE="backupTree", TOKEN="githubToken", PASSWORD="backupPassword";
    private final Set<JobParameters> jobs=ConcurrentHashMap.newKeySet();

    static void schedule(Context c,int type) {
        JobInfo.Builder job=new JobInfo.Builder(type,new ComponentName(c,ArchiveJob.class))
                .setPeriodic(6*3600_000L).setPersisted(true);
        if (type==GITHUB) job.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
        else job.setRequiresBatteryNotLow(true);
        c.getSystemService(JobScheduler.class).schedule(job.build());
    }
    static void disable(Context c,int type) {
        c.getSystemService(JobScheduler.class).cancel(type);
        SharedPreferences.Editor edit=Prefs.prefs(c).edit();
        if (type==GITHUB) edit.remove(TOKEN).remove("repoId").remove("repo").remove("next").remove("folder").remove("zone").remove("pending");
        else edit.remove(PASSWORD).remove(TREE);
        edit.remove("status"+type).remove("last"+type).apply();
    }
    @Override public boolean onStartJob(JobParameters params) {
        WaylogApp app=(WaylogApp)getApplication();
        jobs.add(params);
        app.exports.execute(() -> {
            if (!jobs.contains(params)) return;
            run(app,params.getJobId(),false,()->jobs.contains(params));
            app.main.post(() -> { if (jobs.remove(params)) jobFinished(params,false); });
        });
        return true;
    }
    @Override public boolean onStopJob(JobParameters params) {
        jobs.remove(params);
        return false;
    }
    static String run(WaylogApp app,int type,boolean manual,BooleanSupplier running) {
        SharedPreferences p=Prefs.prefs(app);
        LocalDate today=LocalDate.now();
        String result;
        try {
            if (type==BACKUP) {
                if (!p.contains(TREE) || (!manual && today.toString().equals(p.getString("last"+type,""))))
                    return "Already backed up today";
                backup(app,Uri.parse(p.getString(TREE,"")));
                result="Encrypted backup saved · "+today;
            } else {
                if (!p.contains(TOKEN)) return "Daily export disabled";
                ZoneId zone=ZoneId.of(p.getString("zone",ZoneId.systemDefault().getId()));
                GithubExport github=new GithubExport(p.getString("repo",""),Vault.open(app,TOKEN));
                result=DailyExport.send(app.store,p,app.getCacheDir(),()->Prefs.places(app),
                        LocalDate.now(zone),zone,github,running);
            }
            p.edit().putString("last"+type,today.toString()).apply();
        } catch (GithubExport.Rejected e) {
            result=e.getMessage();
        } catch (Exception e) {
            result= type==BACKUP ? "Backup failed. Check folder access and free space." :
                    "Upload failed. Check your connection. Waylog will retry.";
        }
        if (running.getAsBoolean() && p.contains(type==GITHUB?TOKEN:TREE)) p.edit().putString("status"+type,result).apply();
        return result;
    }
    private static void backup(WaylogApp app,Uri tree) throws Exception {
        String pass=Vault.open(app,PASSWORD);
        ContentResolver resolver=app.getContentResolver();
        Uri directory=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
        Uri file=DocumentsContract.createDocument(resolver,directory,"application/octet-stream",
                "Waylog-"+LocalDate.now()+"-"+System.currentTimeMillis()+".waylog");
        if (file==null) throw new IOException();
        try (OutputStream out=resolver.openOutputStream(file,"wt");
             Writer writer=Vault.encrypt(out,pass)) {
            app.store.export(TimeRange.preset(TimeRange.Kind.ALL),writer);
        } catch (Exception e) {
            DocumentsContract.deleteDocument(resolver,file);
            throw e;
        }
    }
}
