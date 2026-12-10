package com.novahub.overlay;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Kasa PIN'ini Android Keystore'da parmak iziyle korur (API 28+). */
final class Bio {
    interface Cb {
        void ok(String pin);

        void fail();
    }

    private static final String ALIAS = "nova_bio";
    private static final String PREFS = "nova_bio";

    private Bio() {
    }

    static boolean available(Context c) {
        return Build.VERSION.SDK_INT >= 28
                && c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_FINGERPRINT);
    }

    static void clear(Context c) {
        try {
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply();
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS);
        } catch (Exception ignored) {
        }
    }

    private static SecretKey create() throws Exception {
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setUserAuthenticationRequired(true)
                .build());
        return kg.generateKey();
    }

    private static SecretKey existing() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        return (SecretKey) ks.getKey(ALIAS, null);
    }

    private static void prompt(Context c, Cipher cipher, String title,
                               BiometricPrompt.AuthenticationCallback cb) {
        BiometricPrompt p = new BiometricPrompt.Builder(c)
                .setTitle(title)
                .setNegativeButton("Vazgeç", c.getMainExecutor(), (d, w) -> {
                })
                .build();
        p.authenticate(new BiometricPrompt.CryptoObject(cipher), new CancellationSignal(),
                c.getMainExecutor(), cb);
    }

    static void save(final Context c, final String pin, final Cb cb) {
        if (!available(c)) {
            cb.fail();
            return;
        }
        try {
            clear(c);
            SecretKey k = create();
            Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
            ci.init(Cipher.ENCRYPT_MODE, k);
            prompt(c, ci, "Parmak izini kaydet", new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) {
                    try {
                        Cipher cc = r.getCryptoObject().getCipher();
                        byte[] ct = cc.doFinal(pin.getBytes(StandardCharsets.UTF_8));
                        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putString("iv", Base64.encodeToString(cc.getIV(), Base64.NO_WRAP))
                                .putString("ct", Base64.encodeToString(ct, Base64.NO_WRAP)).apply();
                        cb.ok(pin);
                    } catch (Exception e) {
                        cb.fail();
                    }
                }

                @Override
                public void onAuthenticationError(int code, CharSequence msg) {
                    cb.fail();
                }
            });
        } catch (Exception e) {
            cb.fail();
        }
    }

    static void get(final Context c, final Cb cb) {
        try {
            SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String iv = sp.getString("iv", null), ct = sp.getString("ct", null);
            if (iv == null || ct == null || !available(c)) {
                cb.fail();
                return;
            }
            final byte[] ctb = Base64.decode(ct, Base64.NO_WRAP);
            Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
            ci.init(Cipher.DECRYPT_MODE, existing(), new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
            prompt(c, ci, "Kasayı aç", new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) {
                    try {
                        byte[] pt = r.getCryptoObject().getCipher().doFinal(ctb);
                        cb.ok(new String(pt, StandardCharsets.UTF_8));
                    } catch (Exception e) {
                        cb.fail();
                    }
                }

                @Override
                public void onAuthenticationError(int code, CharSequence msg) {
                    cb.fail();
                }
            });
        } catch (Exception e) {
            clear(c);
            cb.fail();
        }
    }
}
