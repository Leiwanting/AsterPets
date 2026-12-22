package com.laevatain.aster;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * 敏感信息加密存储（API Key 等）。
 *
 * <p>为什么不用 EncryptedSharedPreferences：那个库属于 androidx.security，
 * 而本项目是直接拿 android.jar 编译的（见 build.sh），没有 androidx 依赖链。
 * 这里用 Android Keystore + AES-GCM 自己实现，零依赖。
 *
 * <p>安全模型：
 * <ul>
 *   <li>密钥在 Keystore 内生成，<b>永不离开</b> —— 应用拿不到密钥本身，
 *       只能请求 Keystore 用它做加解密</li>
 *   <li>即使有人 root 后导出 /data/data 下的 SharedPreferences，
 *       拿到的也只是密文；没有这台设备上的 Keystore 就解不开</li>
 *   <li>AES-GCM 带认证标签，密文被篡改会解密失败而不是解出错误数据</li>
 * </ul>
 *
 * <p>已知局限：恶意应用如果能在这个进程里执行代码（或者用户自己装了
 * 带 root 的环境并主动导出），仍有可能调用本类把明文解出来。
 * Keystore 防的是「静态数据泄漏」，不是「进程内攻击」。
 * 这对「防止别人拿到数据库就能看到 key」这个目标已经足够。
 */
public final class SecretStore {

    private static final String PREFS = "aster_secret";
    private static final String KEY_ALIAS = "aster_secret_key";
    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final String TRANSFORM = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;
    private static final int GCM_IV_BYTES = 12;

    private SecretStore() { }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 取（或首次创建）Keystore 里的 AES 密钥 */
    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance(ANDROID_KEYSTORE);
        ks.load(null);
        KeyStore.Entry e = ks.getEntry(KEY_ALIAS, null);
        if (e instanceof KeyStore.SecretKeyEntry) {
            return ((KeyStore.SecretKeyEntry) e).getSecretKey();
        }
        // 首次：生成一把 256 位 AES 密钥，存进 Keystore
        KeyGenerator kg = KeyGenerator.getInstance("AES", ANDROID_KEYSTORE);
        kg.init(new android.security.keystore.KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                android.security.keystore.KeyProperties.PURPOSE_ENCRYPT
                        | android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                // 不设 setUserAuthenticationRequired：桌宠要在后台无交互地发请求，
                // 要求每次解密都走生物识别会直接让功能不可用。
                .build());
        return kg.generateKey();
    }

    /**
     * 加密写入。空串视为删除。
     *
     * @return 是否成功
     */
    public static boolean put(Context c, String name, String plain) {
        try {
            if (plain == null || plain.length() == 0) {
                sp(c).edit().remove(name).apply();
                return true;
            }
            Cipher ci = Cipher.getInstance(TRANSFORM);
            ci.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = ci.getIV();
            byte[] ct = ci.doFinal(plain.getBytes("UTF-8"));
            // 存成 base64(iv) + ":" + base64(密文)，IV 每次随机所以必须一起存
            String v = Base64.encodeToString(iv, Base64.NO_WRAP)
                    + ":" + Base64.encodeToString(ct, Base64.NO_WRAP);
            sp(c).edit().putString(name, v).apply();
            return true;
        } catch (Throwable t) {
            LogCat.log(c, "SECRET", "encrypt failed for " + name + ": " + t);
            return false;
        }
    }

    /**
     * 解密读取。
     *
     * @return 明文；不存在或解密失败返回 ""
     */
    public static String get(Context c, String name) {
        try {
            String v = sp(c).getString(name, "");
            if (v == null || v.length() == 0) return "";
            int sep = v.indexOf(':');
            if (sep <= 0) return "";
            byte[] iv = Base64.decode(v.substring(0, sep), Base64.NO_WRAP);
            byte[] ct = Base64.decode(v.substring(sep + 1), Base64.NO_WRAP);
            if (iv.length != GCM_IV_BYTES) return "";
            Cipher ci = Cipher.getInstance(TRANSFORM);
            ci.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(ci.doFinal(ct), "UTF-8");
        } catch (Throwable t) {
            // 密钥丢失（换机 / 恢复出厂）会导致解密失败，此时按「没配过」处理
            LogCat.log(c, "SECRET", "decrypt failed for " + name + ": " + t);
            return "";
        }
    }

    /** 是否有值（不解密，只看存在性 —— 用于界面显示「已配置」而不暴露明文） */
    public static boolean has(Context c, String name) {
        try {
            String v = sp(c).getString(name, "");
            return v != null && v.length() > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void remove(Context c, String name) {
        try { sp(c).edit().remove(name).apply(); } catch (Throwable t) { }
    }
}
