package app.waylog.tracker;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Interoperable with the local viewer's Web Crypto implementation. */
final class DailyCipher {
    private static final byte[] MAGIC="WAYLOG02".getBytes(StandardCharsets.US_ASCII);
    private static Cipher cipher(int mode,String pass,byte[] header) throws Exception {
        if (pass==null || pass.length()<12) throw new IOException("Passphrase required");
        PBEKeySpec spec=new PBEKeySpec(pass.toCharArray(),Arrays.copyOfRange(header,8,24),600000,256);
        byte[] key;
        try { key=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(); }
        finally { spec.clearPassword(); }
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,header,24,12));
        c.updateAAD(header);
        Arrays.fill(key,(byte)0);
        return c;
    }

    static Writer writer(OutputStream output,String pass) throws Exception {
        byte[] header=new byte[36];
        new SecureRandom().nextBytes(header);
        System.arraycopy(MAGIC,0,header,0,8);
        Cipher c=cipher(Cipher.ENCRYPT_MODE,pass,header);
        output.write(header);
        return new BufferedWriter(new OutputStreamWriter(new CipherOutputStream(output,c),StandardCharsets.UTF_8));
    }

    static Reader reader(InputStream input,String pass) throws Exception {
        byte[] header=new byte[36];
        new DataInputStream(input).readFully(header);
        if (!Arrays.equals(Arrays.copyOf(header,8),MAGIC)) throw new IOException();
        Cipher c=cipher(Cipher.DECRYPT_MODE,pass,header);
        return new BufferedReader(new InputStreamReader(new CipherInputStream(input,c),StandardCharsets.UTF_8));
    }
}
