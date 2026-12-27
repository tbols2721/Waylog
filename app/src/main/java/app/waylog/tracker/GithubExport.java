package app.waylog.tracker;

import android.util.Base64;
import android.util.Base64OutputStream;
import org.json.JSONObject;
import java.io.*;
import java.net.URL;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import javax.net.ssl.HttpsURLConnection;

/** Only private GitHub.com repositories are supported. Never forward credentials on redirects. */
final class GithubExport implements DailyExport.Destination {
    static final class Rejected extends IOException {
        Rejected(String message) { super(message); }
    }
    interface ConnectionFactory { HttpURLConnection open(URL url) throws IOException; }
    private final ConnectionFactory transport;
    final String repo;
    private final String token;
    GithubExport(String repo,String token) throws IOException {
        this(repo,token,url->(HttpsURLConnection)url.openConnection());
    }
    GithubExport(String repo,String token,ConnectionFactory transport) throws IOException {
        this.transport=transport;
        if (!repo.matches("[a-zA-Z0-9][a-zA-Z0-9-]{0,38}/[a-zA-Z0-9_][a-zA-Z0-9_.-]{0,99}") ||
                token.length()<20 || !token.matches("[A-Za-z0-9_]+"))
            throw new Rejected("Check the owner/repository and token.");
        this.repo=repo;
        this.token=token;
    }
    private HttpURLConnection connect(String suffix) throws IOException {
        HttpURLConnection c=transport.open(new URL("https://api.github.com/repos/"+repo+suffix));
        c.setUseCaches(false);
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(15_000);
        c.setReadTimeout(40_000);
        c.setRequestProperty("Authorization","Bearer "+token);
        c.setRequestProperty("User-Agent","Waylog-Android/1.6.2");
        c.setRequestProperty("Accept","application/vnd.github+json");
        return c;
    }
    static void requirePrivate(String expected,String actual,boolean hidden,long requested,long actualId) throws Rejected {
        if (!hidden || !expected.equalsIgnoreCase(actual) || actualId<=0 || (requested!=0 && requested!=actualId))
            throw new Rejected("Upload blocked. The repository must be private and unchanged.");
    }
    long verify(long expected) throws Exception {
        HttpURLConnection c=connect("");
        try {
            int code=c.getResponseCode();
            if (code!=200) throw new Rejected("GitHub access failed ("+code+"). Check the repository and token.");
            StringBuilder body=new StringBuilder();
            try (BufferedReader reader=new BufferedReader(new InputStreamReader(c.getInputStream(),StandardCharsets.UTF_8))) {
                String line;
                while ((line=reader.readLine())!=null) body.append(line);
            }
            JSONObject info=new JSONObject(body.toString());
            long id=info.getLong("id");
            requirePrivate(repo,info.getString("full_name"),info.getBoolean("private") &&
                    "private".equals(info.optString("visibility")),expected,id);
            return id;
        } finally { c.disconnect(); }
    }
    private void validate(String path,long id) throws IOException {
        if (id<=0 || !path.matches("waylog/[a-f0-9-]+/[0-9-]+\\.wlg")) throw new IOException();
    }
    @Override public boolean alreadySaved(String path,long id,String digest) throws Exception {
        validate(path,id);
        verify(id);
        HttpURLConnection c=connect("/contents/"+path);
        try {
            c.setRequestProperty("Accept","application/vnd.github.raw+json");
            int code=c.getResponseCode();
            if (code==404) return false;
            if (code!=200) throw new IOException();
            try (InputStream input=c.getInputStream()) {
                if (!digest.equals(DailyExport.digest(input)))
                    throw new Rejected("Another file exists for this date. Move it before retrying.");
                return true;
            }
        } finally { c.disconnect(); }
    }
    @Override public void upload(File file,String path,long id,BooleanSupplier enabled) throws Exception {
        validate(path,id);
        if (file.length()>70L*1024*1024) throw new Rejected("Day exceeds the upload limit.");
        verify(id);
        if (!enabled.getAsBoolean()) throw new InterruptedIOException();
        HttpURLConnection c=connect("/contents/"+path);
        try {
            c.setRequestMethod("PUT");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type","application/json");
            byte[] start="{\"message\":\"Save daily Waylog export\",\"content\":\"".getBytes(StandardCharsets.US_ASCII);
            c.setFixedLengthStreamingMode(start.length+4*((file.length()+2)/3)+2);
            try (OutputStream out=new BufferedOutputStream(c.getOutputStream());
                 InputStream in=new BufferedInputStream(new FileInputStream(file))) {
                out.write(start);
                try (Base64OutputStream encoder=new Base64OutputStream(out,Base64.NO_WRAP|Base64.NO_CLOSE)) {
                    byte[] buf=new byte[32*1024];
                    int n;
                    while ((n=in.read(buf))!=-1) {
                        if (!enabled.getAsBoolean()) throw new InterruptedIOException();
                        encoder.write(buf,0,n);
                    }
                }
                out.write('"');
                out.write('}');
            }
            int code=c.getResponseCode();
            if (code!=201) throw new Rejected(String.format(Locale.US,
                    "GitHub refused the file (%d). Check Contents write access and existing files.",code));
        } finally { c.disconnect(); }
    }
}
