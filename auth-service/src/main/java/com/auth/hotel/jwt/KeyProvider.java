package com.auth.hotel.jwt;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The RSA key pair that signs tokens. Production: the same key pair is mounted
 * into every auth-service replica (Kubernetes Secret) so tokens signed by one
 * replica verify everywhere. Without key files a temporary key is generated
 * (fine for one local instance, but tokens die with the process).
 *
 * Create the files with scripts/gen-keys.sh (PKCS#8 private key, X.509 public
 * key, both PEM).
 */

@Component
public class KeyProvider {

	private static final Logger log = LoggerFactory.getLogger(KeyProvider.class);

	private final RSAKey rsaKey;

	public KeyProvider(@Value("${auth.jwt.private-key-path:}") String privatePath,
			@Value("${auth.jwt.public-key-path:}") String publicPath) throws Exception {
		KeyPair pair;
		if (exists(privatePath) && exists(publicPath)) {
			PrivateKey priv = KeyFactory.getInstance("RSA")
					.generatePrivate(new PKCS8EncodedKeySpec(readPem(privatePath)));
			PublicKey pub = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(readPem(publicPath)));
			pair = new KeyPair(pub, priv);
			log.info("JWT signing key loaded from {}", privatePath);
		} else {
			log.warn("No JWT key files found: generating a TEMPORARY key. Run scripts/gen-keys.sh for a stable key.");
			KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
			gen.initialize(2048);
			pair = gen.generateKeyPair();
		}
		// 'kid' lets the other services pick the right key when keys are rotated
		byte[] digest = MessageDigest.getInstance("SHA-256").digest(pair.getPublic().getEncoded());
		String kid = Base64.getUrlEncoder().withoutPadding().encodeToString(digest).substring(0, 16);
		this.rsaKey = new RSAKey.Builder((RSAPublicKey) pair.getPublic()).privateKey(pair.getPrivate()).keyID(kid)
				.build();
	}

	private static boolean exists(String path) {
		return path != null && !path.isBlank() && Files.exists(Path.of(path));
	}

	private static byte[] readPem(String path) throws IOException {
		String pem = Files.readString(Path.of(path), StandardCharsets.UTF_8)
				.replaceAll("-----(BEGIN|END)[^-]+-----", "") // drop the header and footer lines
				.replaceAll("\\s", ""); // and the line breaks
		return Base64.getDecoder().decode(pem);
	}

	public RSAKey rsaKey() {
		return rsaKey;
	}

	/**
	 * The public half as a JWKS document, served at /auth/jwks for every other
	 * service.
	 */
	public String publicJwks() {
		return new JWKSet(rsaKey.toPublicJWK()).toString();
	}

}
