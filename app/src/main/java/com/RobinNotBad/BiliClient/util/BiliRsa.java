package com.RobinNotBad.BiliClient.util;

import android.util.Base64;

import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;

import javax.crypto.Cipher;

/**
 * bilimiao2 {@code RSAUtil.kt} 的 Java 移植（GPL-3.0），用于 B 站 passport 密码 / 短信登录。
 *
 * <p>对齐原实现：去掉 PEM 头尾后 Base64 解出 X.509 公钥，
 * RSA/ECB/PKCS1Padding 加密 (hash + password) 或随机串，再 Base64 输出并去掉换行。
 */
public final class BiliRsa {

    private BiliRsa() {
    }

    /** 对齐 RSAUtil.rsaPassword()。 */
    public static String password(String plainPassword, String publicKeyPem, String hash)
            throws Exception {
        return encrypt(hash + plainPassword, publicKeyPem);
    }

    /** 对齐 RSAUtil.decryptByPublicKey()。 */
    public static String encrypt(String data, String publicKeyPem) throws Exception {
        String b64 = publicKeyPem
                .replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replace("\n", "")
                .replace("\r", "")
                .trim();
        byte[] keyBytes = Base64.decode(b64, Base64.DEFAULT);
        X509EncodedKeySpec keySpec = new X509EncodedKeySpec(keyBytes);
        PublicKey pubKey = KeyFactory.getInstance("RSA").generatePublic(keySpec);
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, pubKey);
        byte[] encrypted = cipher.doFinal(data.getBytes("UTF-8"));
        return Base64.encodeToString(encrypted, Base64.DEFAULT)
                .replace("\n", "").replace("\r", "");
    }
}
