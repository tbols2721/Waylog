package app.waylog.tracker;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import com.google.crypto.tink.subtle.AesGcmHkdfStreaming;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;

/** Device-bound storage for the two independent, user-supplied secrets. */
final class Vault {
    private static final String STORE="AndroidKeyStore";
    private static final byte[] MAGIC="WAYLOG1".getBytes(StandardCharsets.US_ASCII);

    private static synchronized SecretKey key() throws GeneralSecurityException, IOException {
        String alias="waylog.local";
        KeyStore ks=KeyStore.getInstance(STORE);
        ks.load(null);
        if (ks.containsAlias(alias)) return (SecretKey) ks.getKey(alias,null);
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,STORE);
        generator.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return generator.generateKey();
    }
    static String seal(String purpose,String secret) throws Exception {
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,key());
        c.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
        return Base64.encodeToString(c.getIV(),Base64.NO_WRAP)+"."+
                Base64.encodeToString(c.doFinal(secret.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
    }
    static String open(Context context,String purpose) throws Exception {
        String[] pieces=Prefs.prefs(context).getString(purpose,"").split("\\.");
        if (pieces.length!=2) throw new IOException();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(pieces[0],Base64.NO_WRAP)));
        c.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
        return new String(c.doFinal(Base64.decode(pieces[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }

    private static AesGcmHkdfStreaming stream(String pass,byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec=new PBEKeySpec(pass.toCharArray(),salt,600_000,256);
        byte[] key=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        spec.clearPassword();
        return new AesGcmHkdfStreaming(key,"HmacSha256",32,65536,0);
    }
    static Writer encrypt(OutputStream out,String pass) throws Exception {
        byte[] salt=new byte[16];
        new SecureRandom().nextBytes(salt);
        out.write(MAGIC);
        out.write(salt);
        return new BufferedWriter(new OutputStreamWriter(stream(pass,salt).newEncryptingStream(out,MAGIC),StandardCharsets.UTF_8));
    }
    static Reader decrypt(InputStream input,String pass) throws Exception {
        DataInputStream in=new DataInputStream(input);
        byte[] tag=new byte[MAGIC.length], salt=new byte[16];
        in.readFully(tag);
        in.readFully(salt);
        if (!Arrays.equals(tag,MAGIC)) throw new IOException("Invalid backup");
        return new BufferedReader(new InputStreamReader(stream(pass,salt).newDecryptingStream(in,MAGIC),StandardCharsets.UTF_8));
    }
}
