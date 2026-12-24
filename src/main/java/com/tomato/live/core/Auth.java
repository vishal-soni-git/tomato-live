package com.tomato.live.core;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

@Component
public class Auth {
	@Value("${tomato.jwt-secret}")
	private String secret;

	public String issue(String id, String role) {
		String header = Base64.getUrlEncoder().withoutPadding()
				.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
		String payload = Base64.getUrlEncoder().withoutPadding()
				.encodeToString(("{\"sub\":\"" + id + "\",\"role\":\"" + role + "\",\"exp\":"
						+ (System.currentTimeMillis() / 1000 + 86400) + "}").getBytes(StandardCharsets.UTF_8));
		String content = header + "." + payload;
		return content + "." + sign(content);

	}

	public String[] verify(String token) {
		try {
			String[] p = token.split("\\.", 3);
			if (p.length != 3 || !sign(p[0] + "." + p[1]).equals(p[2]))
				return null;
			String payload = new String(Base64.getUrlDecoder().decode(p[1]), StandardCharsets.UTF_8);
			java.util.regex.Matcher m = java.util.regex.Pattern.compile(
					".*\\\"sub\\\":\\\"([^\\\"]+)\\\".*\\\"role\\\":\\\"([^\\\"]+)\\\".*\\\"exp\\\":([0-9]+).*",
					java.util.regex.Pattern.DOTALL).matcher(payload);
			if (!m.matches() || Long.parseLong(m.group(3)) < System.currentTimeMillis() / 1000)
				return null;
			return new String[] { m.group(1), m.group(2) };

		} catch (Exception e) {
			return null;

		}

	}

	private String sign(String s) {
		try {
			Mac m = Mac.getInstance("HmacSHA256");
			m.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return Base64.getUrlEncoder().withoutPadding()
					.encodeToString(m.doFinal(s.getBytes(StandardCharsets.UTF_8)));

		} catch (Exception e) {
			throw new IllegalStateException(e);

		}

	}

	public static String id() {
		return UUID.randomUUID().toString();

	}
}
