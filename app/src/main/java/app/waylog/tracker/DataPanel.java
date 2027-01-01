package app.waylog.tracker;

import android.content.*;
import android.net.Uri;
import android.widget.EditText;
import android.widget.TextView;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.UUID;

final class DataPanel {
    static final int IMPORT=50,RESTORE=51,FOLDER=52,VERIFY=53,DAILY=54,GOOGLE=55;
    private final MainActivity a;
    private final WaylogApp app;
    private final SharedPreferences prefs;
    final HistoryPanel history;
    DataPanel(MainActivity activity) {
        a=activity; app=a.app; prefs=Prefs.prefs(a);history=new HistoryPanel(a);
    }
    void options() {
        Ui.Sheet s=a.ui.new Sheet("Data & privacy");
        s.option("Help for privacy & data","Understand imports, exports and protection",0,false,()->new HelpGuide(a,this::options).show("Privacy & data"));
        s.option("Daily GitHub export",prefs.contains(ArchiveJob.TOKEN)?(prefs.contains(ArchiveJob.DAILY_KEY)?"Encrypted · ":"Paused · set passphrase · ")+prefs.getString("repo",""):"Off · private repository only",0,false,this::github);
        s.option("Encrypted backups",prefs.contains(ArchiveJob.TREE)?"Daily backup enabled":"Choose a folder and passphrase",0,false,this::backup);
        s.option("Import Waylog JSON","Merge GPS history and skip duplicates",0,false,()->pick(IMPORT));
        s.option("Import GPX, KML/KMZ or CSV","Preview date range and duplicate count",0,false,history::options);
        s.option("Import history & undo","Review supported route-file batches",0,false,history::batches);
        s.option("Delete selected dates…","Preview count before deleting local GPS fixes",0,false,history::deleteDates);
        s.option("Import Google Timeline","Location records, Timeline paths or semantic segments in JSON",0,false,()->pick(GOOGLE));
        s.option("Import encrypted day","Open a GitHub .wlg file",0,false,()->pick(DAILY));
        s.option("Verify a backup","Check a .waylog file without changing history",0,false,()->pick(VERIFY));
        s.option("Sharing privacy","Private zones and endpoint masking",0,false,this::sharing);
        s.option("Restore encrypted backup","Open a .waylog file with its passphrase",0,false,()->pick(RESTORE));
        s.option("App lock · "+(a.guard.enabled()?"On":"Off"),"Use biometrics or device credentials",0,false,a.guard::toggle);
        s.option("Saved places & privacy","Manage private zones for all exports",0,false,a.explore::places);
        s.show();
    }
    void sharing() {
        Ui.Sheet s=a.ui.new Sheet("Sharing privacy");
        s.line("In addition to private zones, remove points near both ends of every selected recording session. Applies to all shared formats and GitHub uploads. Does not affect recovery backups or existing files.",false);
        for (int meters:new int[]{0,100,250,500,1000}) {
            s.option(meters==0?"Private zones only":"Also hide "+meters+" m at each end",null,0,prefs.getInt("trim",0)==meters,
                    ()->prefs.edit().putInt("trim",meters).apply());
        }
        s.show();
    }
    void choose(TimeRange window) {
        Ui.Sheet s=a.ui.new Sheet("Export format");
        s.line(a.screen.rangeTitle(window)+" · Private zones omitted"+(prefs.getInt("trim",0)>0?" · hiding "+prefs.getInt("trim",0)+" m at each end":""),false);
        s.option("Trip report & map poster","Preview a masked PDF or PNG",0,false,()->a.report.preview(window));
        for (Exchange.Format format : Exchange.Format.values()) {
            String detail=switch(format) {
                case JSON -> "Full GPS details · compatible with the desktop viewer";
                case CSV -> "One row for each saved fix";
                case GPX -> "Time-stamped track segments";
                case GEOJSON -> "Point features with GPS properties";
                case MILEAGE -> "Travel purpose, activity, miles and kilometers";
            };
            s.option(format.label,detail,0,false,()->a.createFile(window,format));
        }
        s.show();
    }
    private void pick(int code) {
        try {
            if (code==FOLDER) {
                a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|
                                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),code);
            } else a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),code);
        } catch (ActivityNotFoundException e) { app.message("Enable the Files app to continue."); }
    }

    void result(int code,Uri uri) {
        if(history.result(code,uri))return;
        if (code==FOLDER) {
            Ui.Sheet s=a.ui.new Sheet("Backup passphrase");
            s.line("Keep this passphrase somewhere safe. A lost passphrase cannot be recovered. Use 12 characters or more.",false);
            EditText pass=s.input("Passphrase","",true);
            EditText repeat=s.input("Confirm passphrase","",true);
            s.action("Enable and back up now",()->{
                String password=pass.getText().toString();
                if (password.length()<12 || !password.contentEquals(repeat.getText())) {
                    app.message("Use matching passphrases with at least 12 characters."); return;
                }
                try {
                    a.getContentResolver().takePersistableUriPermission(uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                    prefs.edit().remove("chain").remove("checkpoint").remove("baseDate").putString(ArchiveJob.TREE,uri.toString())
                            .putString(ArchiveJob.PASSWORD,Vault.seal(ArchiveJob.PASSWORD,password)).apply();
                    ArchiveJob.schedule(a,ArchiveJob.BACKUP);
                    s.dialog.dismiss();
                    run(ArchiveJob.BACKUP);
                } catch (Exception e) { app.message("Unable to secure this folder. Pick another folder."); }
            });
            s.show();
        } else if (code==IMPORT || code==GOOGLE || code==RESTORE || code==VERIFY || code==DAILY) {
            Ui.Sheet s=a.ui.new Sheet(code==VERIFY?"Verify backup":(code==IMPORT||code==GOOGLE)?"Import history":"Restore history");
            s.line(code==VERIFY?"Check authentication, point count and structure without importing.":code==RESTORE?
                "Restore the full file first, then its changes in order. Existing points are kept. Restored trip labels can replace matching labels.":
                "Merge GPS points into your local history. Existing points will be kept. Only open files you trust.",false);
            EditText pass=(code==IMPORT||code==GOOGLE) ? null : s.input(code==DAILY?"Export passphrase":"Backup passphrase","",true);
            s.action(code==VERIFY?"Verify":"Merge history",()->{
                s.dialog.dismiss();
                merge(uri,pass==null?null:pass.getText().toString(),code);
            });
            s.show();
        }
    }

    private void merge(Uri uri,String pass,int code) {
        if ((code!=VERIFY && app.status!=WaylogApp.Status.OFF) || app.exporting) {
            app.message("Finish exporting and stop tracking before importing."); return;
        }
        app.exporting=true;
        a.onStateChanged();
        app.exports.execute(()->{
            String result;
            try (InputStream in=app.getContentResolver().openInputStream(uri);
                 Reader input=pass==null?new BufferedReader(new InputStreamReader(code==GOOGLE?TimelineJsonBudget.bounded(in,TimelineJsonBudget.MAX_BYTES):in,StandardCharsets.UTF_8)):code==DAILY?DailyCipher.reader(in,pass):Vault.decrypt(in,pass)) {
                if(code!=VERIFY&&!HistoryEdit.drainMetadata(app.store,prefs))throw new IOException();
                long count=code==GOOGLE?TimelineImport.merge(app.store,input):code==VERIFY?HistoryArchive.verify(input):Exchange.merge(app.store,input,
                        code==RESTORE?new HistoryArchive.Recovery(prefs):null);
                result=String.format(Locale.getDefault(),code==VERIFY?"Verified %,d GPS points":"Added %,d new GPS points",count);
            } catch (HistoryArchive.MissingBase e) {
                result="Restore the full archive and all earlier changes in this chain first.";
            } catch (Exception e) {
                result="Import failed. Check the file format or passphrase.";
            }
            String message=result;
            app.main.post(()->{
                app.exporting=false;
                app.message(message);
                if (app.observer instanceof MainActivity current) {
                    current.onStateChanged();
                    if (code!=VERIFY) current.changeRange(TimeRange.preset(TimeRange.Kind.ALL));
                }
            });
        });
    }

    private void run(int type) {
        app.message(type==ArchiveJob.BACKUP?"Preparing encrypted backup…":"Checking completed days…");
        app.exports.execute(()->{
            String result=ArchiveJob.run(app,type,true,()->true);
            app.main.post(()->app.message(result));
        });
    }
    private void controls(Ui.Sheet sheet,int type) {
        sheet.line(prefs.getString("status"+type,"Waiting for the first scheduled run."),true);
        sheet.option(type==ArchiveJob.BACKUP?"Create full archive now":"Check missed days",null,0,false,()->run(type));
        sheet.option("Turn off","Keep files already saved",0,false,()->{
            ArchiveJob.disable(a,type);
            app.message("Schedule disabled");
        });
    }
    void backup() {
        Ui.Sheet s=a.ui.new Sheet("Encrypted backups");
        s.line("Store a verified full archive with GPS history, private points, places and trip edits. Keep your passphrase safe. Credentials are excluded. New files remain in your chosen folder.",false);
        boolean incremental=prefs.getBoolean("incremental",true);
        s.option("Incremental backups · "+(incremental?"On":"Off"),"Weekly full archive, then daily changes. Keep the full file and restore subsequent changes in date order. Turn off for daily full archives.",0,incremental,()->{
            prefs.edit().putBoolean("incremental",!incremental).apply();backup();
        });
        if (prefs.contains(ArchiveJob.TREE)) controls(s,ArchiveJob.BACKUP);
        else s.action("Choose backup folder",()->{s.dialog.dismiss();pick(FOLDER);});
        s.show();
    }
    void github() {
        Ui.Sheet s=a.ui.new Sheet("Daily GitHub export");
        if (prefs.contains(ArchiveJob.TOKEN)) {
            s.line(prefs.getString("repo","")+" · "+prefs.getString("zone",""),true);
            if (!prefs.contains(ArchiveJob.DAILY_KEY)) {
                s.line("Uploads paused. Protect future exports with a passphrase of 12 or more characters. Existing JSON files on GitHub are unchanged. Keep the passphrase for recovery.",false);
                EditText pass=s.input("Export passphrase","",true),confirm=s.input("Repeat passphrase","",true);
                s.action("Enable encrypted exports",()->{
                    String key=pass.getText().toString();
                    if (key.length()<12 || !key.contentEquals(confirm.getText())) {
                        app.message("Use matching passphrases of at least 12 characters."); return;
                    }
                    try {
                        prefs.edit().putString(ArchiveJob.DAILY_KEY,Vault.seal(ArchiveJob.DAILY_KEY,key))
                                .remove("pending").remove("status"+ArchiveJob.GITHUB).apply();
                        ArchiveJob.schedule(a,ArchiveJob.GITHUB);
                        s.dialog.dismiss();github();
                    } catch (Exception e) {app.message("Could not save passphrase.");}
                });
                s.option("Turn off",null,0,false,()->ArchiveJob.disable(a,ArchiveJob.GITHUB));
                s.show();return;
            }
            s.line("One encrypted .wlg file per completed day. Private zones and empty days are skipped. Use the same passphrase in the local viewer or when importing this file.",false);
            controls(s,ArchiveJob.GITHUB);
        } else {
            s.line("Save one encrypted file per day to your own private GitHub repository. Starts with today’s points after midnight ("+ZoneId.systemDefault().getId()+"). Empty days and private zones are excluded. File dates remain visible. Keep your passphrase safe. It is required for recovery.",false);
            s.line("Create a fine-grained token for just that repository. Set Contents to Read and write. Enter it only here. Waylog stores the token encrypted on this phone.",false);
            s.option("Create a token on GitHub","Open GitHub settings in your browser",0,false,()->{
                try { a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/settings/personal-access-tokens/new"))); }
                catch (ActivityNotFoundException e) { app.message("Open GitHub developer settings in a browser."); }
            });
            EditText repo=s.input("owner/Waylog-data","",false);
            EditText token=s.input("Fine-grained access token","",true);
            EditText pass=s.input("Export passphrase · 12+ characters","",true),confirm=s.input("Repeat passphrase","",true);
            TextView button=s.action("Verify and enable",()->{});
            button.setOnClickListener(v->{
                String target=repo.getText().toString().trim(),secret=token.getText().toString().trim();
                String key=pass.getText().toString();
                if (key.length()<12 || !key.contentEquals(confirm.getText())) {
                    app.message("Use matching passphrases of at least 12 characters.");return;
                }
                button.setEnabled(false);
                app.exports.execute(()->{
                    try {
                        long id=new GithubExport(target,secret).verify(0);
                        String passphrase=Vault.seal(ArchiveJob.DAILY_KEY,key);
                        String secured=Vault.seal(ArchiveJob.TOKEN,secret);
                        app.main.post(()->{
                            if (!s.dialog.isShowing()) return;
                            prefs.edit().putString(ArchiveJob.DAILY_KEY,passphrase).putString("repo",target).putLong("repoId",id)
                                    .putString("next",LocalDate.now().toString()).putString("folder",UUID.randomUUID().toString())
                                    .putString("zone",ZoneId.systemDefault().getId()).remove("pending")
                                    .putString(ArchiveJob.TOKEN,secured).apply();
                            ArchiveJob.schedule(a,ArchiveJob.GITHUB);
                            app.message("Private repository verified. First export after midnight.");
                            s.dialog.dismiss();
                        });
                    } catch (Exception e) {
                        app.main.post(()->{
                            button.setEnabled(true);
                            app.message(e instanceof GithubExport.Rejected ? e.getMessage() : "Couldn’t verify this repository. Check your connection.");
                        });
                    }
                });
            });
        }
        s.show();
    }
}
