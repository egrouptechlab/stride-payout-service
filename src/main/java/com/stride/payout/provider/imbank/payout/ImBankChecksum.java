package com.stride.payout.provider.imbank.payout;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import lombok.experimental.UtilityClass;

/**
 * I&M's MakePayment checksum: the concatenated parts, left-padded to the key size, encrypted with
 * the bank's public key without padding, Base64 encoded, then SHA-256 hashed as hex. The scheme is
 * dictated by the gateway and is not a general-purpose signature.
 */
@UtilityClass
class ImBankChecksum {
    String of(String publicKey, String... parts) {
        try {
            RSAPublicKey key = parse(publicKey);
            byte[] message = String.join("", parts).getBytes(StandardCharsets.UTF_8);
            int size = (key.getModulus().bitLength() + 7) / 8;
            if (message.length >= size) throw new IllegalArgumentException("checksum input too long");
            byte[] padded = new byte[size];
            System.arraycopy(message, 0, padded, size - message.length, message.length);
            Cipher cipher = Cipher.getInstance("RSA/ECB/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] encoded = Base64.getEncoder().encode(cipher.doFinal(padded));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(encoded));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("I&M checksum could not be computed", exception);
        }
    }

    /** Accepts a PEM block, with real or escaped newlines, or the bare Base64 DER body. */
    private RSAPublicKey parse(String publicKey) throws GeneralSecurityException {
        String body = publicKey.replace("\\n", "").replaceAll("-----[^-]+-----", "").replaceAll("\\s", "");
        return (RSAPublicKey) KeyFactory.getInstance("RSA")
                .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(body)));
    }
}
