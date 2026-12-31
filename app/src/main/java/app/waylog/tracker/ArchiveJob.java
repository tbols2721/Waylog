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
    static final String TREE="backupTree", TOKEN="githubToken", DAILY_KEY="dailyPassphrase", PASSWORD="backupPassword";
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
        if (type==GITHUB) edit.remove(TOKEN).remove(DAILY_KEY).remove("repoId").remove("repo").remove("next").remove("folder").remove("zone").remove("pending");
        else edit.remove(PASSWORD).remove(TREE).remove("chain").remove("manifest").remove("sequence").remove("checkpoint").remove("baseDate");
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
                if(!HistoryEdit.drainMetadata(app.store,p))throw new IOException();
                result=backup(app,Uri.parse(p.getString(TREE,"")),manual,today);
            } else {
                if (!p.contains(TOKEN)) return "Daily export disabled";
                if (!p.contains(DAILY_KEY)) return "Paused. Set your GitHub export passphrase.";
                ZoneId zone=ZoneId.of(p.getString("zone",ZoneId.systemDefault().getId()));
                LocalDate exportDay = LocalDate.now(zone);
                if (!manual && p.contains("next") && !LocalDate.parse(p.getString("next", "")).isBefore(exportDay))
                    return "Up to date. Next file after midnight.";
                GithubExport github=new GithubExport(p.getString("repo",""),Vault.open(app,TOKEN));
                result=DailyExport.send(app.store,p,app.getCacheDir(),()->Prefs.places(app),
                        exportDay,zone,github,running,Vault.open(app,DAILY_KEY));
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
    private static String backup(WaylogApp app,Uri tree,boolean manual,LocalDate today) throws Exception {
        SharedPreferences prefs=Prefs.prefs(app);
        boolean full=manual || !prefs.contains("chain") || !prefs.getBoolean("incremental",true) ||
                today.toEpochDay()-prefs.getLong("baseDate",0)>=7;
        long through=app.store.lastId();
        long after=full?0:prefs.getLong("checkpoint",0);
        if (after>through) { full=true; after=0; }
        String chain=full?UUID.randomUUID().toString():prefs.getString("chain","");
        HistoryArchive archive=new HistoryArchive(prefs,chain,after,through);
        int sequence=full?0:prefs.getInt("sequence",0)+1;
        String manifest=archive.changes(full?"{}":prefs.getString("manifest","{}"),sequence);
        if (!full && after==through && archive.metadata.isEmpty() && archive.removed.isEmpty())
            return "No new changes · "+today;
        String kind=full?"Full":"Changes-"+sequence;
        String pass=Vault.open(app,PASSWORD);
        ContentResolver resolver=app.getContentResolver();
        Uri directory=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
        Uri file=DocumentsContract.createDocument(resolver,directory,"application/octet-stream",
                "Waylog-"+today+"-"+System.currentTimeMillis()+"-"+kind+".waylog");
        if (file==null) throw new IOException();
        long count;
        try {
            try (OutputStream out=resolver.openOutputStream(file,"wt");
                 Writer writer=Vault.encrypt(out,pass)) {
                count=Exchange.write(app.store,TimeRange.preset(TimeRange.Kind.ALL),writer,
                        Exchange.Format.JSON,Collections.emptyList(),null,archive);
            }
            try (InputStream in=resolver.openInputStream(file); Reader reader=Vault.decrypt(in,pass)) {
                if (HistoryArchive.verify(reader)!=count) throw new IOException();
            }
        } catch (Exception e) {
            DocumentsContract.deleteDocument(resolver,file);
            throw e;
        }
        if (tree.toString().equals(prefs.getString(TREE,null))) {
            SharedPreferences.Editor edit=prefs.edit().putString("chain",chain).putLong("checkpoint",through)
                    .putInt("sequence",sequence).putString("manifest",manifest);
            if (full) edit.putLong("baseDate",today.toEpochDay());
            if (!edit.commit()) throw new IOException();
        }
        return kind+" verified · "+count+" fixes · "+today;
    }
}
