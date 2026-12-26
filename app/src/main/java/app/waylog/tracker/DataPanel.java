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
    static final int IMPORT=50,RESTORE=51,FOLDER=52;
    private final MainActivity a;
    private final WaylogApp app;
    private final SharedPreferences prefs;
    DataPanel(MainActivity activity) {
        a=activity; app=a.app; prefs=Prefs.prefs(a);
    }
    void options() {
        Ui.Sheet s=a.ui.new Sheet("Data & privacy");
        s.option("Daily GitHub export",prefs.contains(ArchiveJob.TOKEN)?"On · "+prefs.getString("repo",""):"Off · private repository only",0,false,this::github);
        s.option("Encrypted backups",prefs.contains(ArchiveJob.TREE)?"Daily backup enabled":"Choose a folder and passphrase",0,false,this::backup);
        s.option("Import Waylog JSON","Merge GPS history and skip duplicates",0,false,()->pick(IMPORT));
        s.option("Restore encrypted backup","Open a .waylog file with its passphrase",0,false,()->pick(RESTORE));
        s.option("App lock · "+(a.guard.enabled()?"On":"Off"),"Use biometrics or device credentials",0,false,a.guard::toggle);
        s.option("Saved places & privacy","Manage private zones for all exports",0,false,a.explore::places);
        s.show();
    }
    void choose(TimeRange window) {
        Ui.Sheet s=a.ui.new Sheet("Export format");
        s.line(a.screen.rangeTitle(window)+" · Points inside private zones are omitted.",false);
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
                    prefs.edit().putString(ArchiveJob.TREE,uri.toString())
                            .putString(ArchiveJob.PASSWORD,Vault.seal(ArchiveJob.PASSWORD,password)).apply();
                    ArchiveJob.schedule(a,ArchiveJob.BACKUP);
                    s.dialog.dismiss();
                    run(ArchiveJob.BACKUP);
                } catch (Exception e) { app.message("Unable to secure this folder. Pick another folder."); }
            });
            s.show();
        } else if (code==IMPORT || code==RESTORE) {
            Ui.Sheet s=a.ui.new Sheet(code==IMPORT?"Import history":"Restore history");
            s.line("Merge GPS points into your local history. Existing points will be kept. Only open files you trust.",false);
            EditText pass=code==RESTORE ? s.input("Backup passphrase","",true) : null;
            s.action("Merge history",()->{
                s.dialog.dismiss();
                merge(uri,pass==null?null:pass.getText().toString());
            });
            s.show();
        }
    }

    private void merge(Uri uri,String pass) {
        if (app.status!=WaylogApp.Status.OFF || app.exporting) {
            app.message("Finish exporting and stop tracking before importing."); return;
        }
        app.exporting=true;
        a.onStateChanged();
        app.exports.execute(()->{
            String result;
            try (InputStream in=app.getContentResolver().openInputStream(uri);
                 Reader input=pass==null?new BufferedReader(new InputStreamReader(in,StandardCharsets.UTF_8)):Vault.decrypt(in,pass)) {
                long count=Exchange.merge(app.store,input);
                result=String.format(Locale.getDefault(),"Added %,d new GPS points",count);
            } catch (Exception e) {
                result="Import failed. Check the file format or passphrase.";
            }
            String message=result;
            app.main.post(()->{
                app.exporting=false;
                app.message(message);
                if (app.observer instanceof MainActivity current) {
                    current.onStateChanged();
                    current.changeRange(TimeRange.preset(TimeRange.Kind.ALL));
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
        sheet.option(type==ArchiveJob.BACKUP?"Back up now":"Check missed days",null,0,false,()->run(type));
        sheet.option("Turn off","Keep files already saved",0,false,()->{
            ArchiveJob.disable(a,type);
            app.message("Schedule disabled");
        });
    }
    void backup() {
        Ui.Sheet s=a.ui.new Sheet("Encrypted backups");
        s.line("Save a daily encrypted copy of all GPS points, including private zones, to a folder you choose. Keep your passphrase to restore it on another phone. Saved places and settings stay on this device.",false);
        if (prefs.contains(ArchiveJob.TREE)) controls(s,ArchiveJob.BACKUP);
        else s.action("Choose backup folder",()->{s.dialog.dismiss();pick(FOLDER);});
        s.show();
    }
    void github() {
        Ui.Sheet s=a.ui.new Sheet("Daily GitHub export");
        if (prefs.contains(ArchiveJob.TOKEN)) {
            s.line(prefs.getString("repo","")+" · "+prefs.getString("zone",""),true);
            s.line("One JSON file per completed local day, excluding private zones. Empty days are skipped. Android may delay uploads until a connection is available.",false);
            controls(s,ArchiveJob.GITHUB);
        } else {
            s.line("Save one JSON file per day to your own private GitHub repository. Starts with today’s points after midnight ("+ZoneId.systemDefault().getId()+"). Empty days and private zones are excluded. Anyone with repository access can read these files.",false);
            s.line("Create a fine-grained token for just that repository. Set Contents to Read and write. Enter it only here. Waylog stores the token encrypted on this phone.",false);
            s.option("Create a token on GitHub","Open GitHub settings in your browser",0,false,()->{
                try { a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/settings/personal-access-tokens/new"))); }
                catch (ActivityNotFoundException e) { app.message("Open GitHub developer settings in a browser."); }
            });
            EditText repo=s.input("owner/Waylog-data","",false);
            EditText token=s.input("Fine-grained access token","",true);
            TextView button=s.action("Verify and enable",()->{});
            button.setOnClickListener(v->{
                String target=repo.getText().toString().trim(),secret=token.getText().toString().trim();
                button.setEnabled(false);
                app.exports.execute(()->{
                    try {
                        long id=new GithubExport(target,secret).verify(0);
                        String secured=Vault.seal(ArchiveJob.TOKEN,secret);
                        app.main.post(()->{
                            if (!s.dialog.isShowing()) return;
                            prefs.edit().putString("repo",target).putLong("repoId",id)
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
