// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.exchange;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * Exact whole-file identities of known faulty standalone samples, not a repair for user-authored MPOs.
 * The four published v0.1.0.1290/v0.1.0.1345 samples and three equivalent pre-history editions
 * are recognized separately. An absent, later empty CCPM history is the only entry difference
 * between each of the three early samples and its already-supported faulty edition.
 * Further published editions whose every time is nine hours late have their own corrected archive,
 * in which only those times differ; the unevenly shifted "CCPM sample" editions are not listed.
 * Use the publisher's complete fixed archive (including its original manifest); the original
 * archive is never edited. An identical content.xml alone is insufficient authorization,
 * since published archives can contain different CCPM history despite identical schedules.
 */
public final class LegacyCcpmSampleCatalog {
	private static final Correction ENGLISH_PATH = new Correction(
		4368, "3737f2bfba23c239ecd61ff64824603b9c04e7682ceaa014b73205292ac56b9e",
		"english-path", 4127, "6e47b41832e793032f1f727c3516a6ac6a00235ccda5313d90525c92f69c3545");
	private static final Correction JAPANESE_PATH = new Correction(
		4511, "0102b947501f88b3aff2994ef0b28ef5a2855feeb810d9174c9059127e1a878e",
		"japanese-path", 4296, "f1292bc9404c44d493f58f91e41fecf631652875f8e0cc710ff5691c4e7751fb");
	private static final Correction STANDARD = new Correction(
		5050, "d5908c4874212e58454057206ab5bbde0fc325f77bab58db4cb2ad4437b22dd5",
		"standard-japanese", 4786, "14c3350bf9d89592132a0641456989c352aa83a60b1d7edcab1d7ba622de289d");
	private static final List<Correction> ALLOWED = List.of(ENGLISH_PATH, JAPANESE_PATH, STANDARD,
		new Correction(5292, "7f86952aad5dfe0983a32b873ddfd8cb4ea8800a39c482ad48cb9cc3c5a9794f",
			"standard-history-japanese", 5028, "5883cd1f8f0ce1a8218c242dccf77a101d41c7ea2f263797dbd8a8d1f80f9410"),
		// The path-comparison pair is from 3cb51b298; the standard sample from 5e463c763.
		ENGLISH_PATH.forOriginal(4256, "579265f6888daf3d389ee6a51d8c287a1ae092bda2e0aa021ac9499605132ce5"),
		JAPANESE_PATH.forOriginal(4399, "6e35da2bc9319fe1f42ea3569f2f86c455934a9a06ff3253dea3853d0d2b7c57"),
		STANDARD.forOriginal(4938, "442053ca1135ecb799e454c83162195d9d405d16aa3bb427474e3421a184149b"),
		// The two f349ebd99 Japanese editions carry one original observation.
		new Correction(4635, "48179b852221618e302cc808f36cf4fa2018ab98ffed57261d5bfa868bd85815",
			"one-observation-path-ja", 4655, "628436606edc02597f9231c9ce7b8007e1d98648fdf80311eef465c1d4c4d794"),
		new Correction(5174, "43b4369cc8a706834fa53780e262fc297f6f460b841c0b22617a5402829b220a",
			"one-observation-standard-ja", 5152, "004a15e0959245622f36fd7d2ccb969227b537270fceb5548b0039cd809a7be0"),
		// The f349ebd99 English edition also carries one observation.
		new Correction(4492, "3a0455683b5f4e5dff4af46c97216ba3d0b45cef31b7ef655f24624cab86c019",
			"one-observation-path-en", 4463, "d43e90b3503abf303b020d2d162dbe3c5f72c7a018af5f4013d0ecbfdd1d93f0"),
		// Earlier editions, each corrected from its own archive; the name ends with the source commit.
		new Correction(4337, "153b87901a0ad638879bac0e4e0db927642021149efa8574305ffc01cac34195",
			"path-en-ef4cde38e", 4220, "4748bea31866ea89c0e531867cf9f7f44f9614207515938989ff50e9e8ddee5b"),
		new Correction(4485, "fe5027e1fc1c0f281ebaf1edd2fb282835b7005194bce80f542b3ed094c9bde8",
			"path-ja-ef4cde38e", 4377, "e36d8e0b25d21a4f3c083362864fc2d0f9ba5b958da7fbb41762800fd18ba374"),
		new Correction(5325, "34a732c49450659fd278df0366d41bd49911da16bf768d03f3b306fe1b893168",
			"path-en-77835ec9b", 5054, "91b5950b6e60065785f09a356a0d48eb0b6febb90976f95288defe76f6b10e7a"),
		new Correction(5416, "835046f218d309d0a07831c04f5bb2145b7c8d84bfc6d7d79b89f63f1461de48",
			"path-ja-77835ec9b", 5157, "16a4a0a474f9f0b881b0988d6a118a8da3ba12e874ce65d7eea3ba0c6f3a2bc5"),
		new Correction(4927, "1814e82172dab73da159f34ee1d5101b2a7861bad45310e445d86d131830952c",
			"standard-ja-838763ca1", 4836, "8240856b904e9393e356bdb2abeb555f4932761e8dc6664985e31a5d60c7f0ea"),
		new Correction(5095, "dd1d2919e2140d691892d461f8d0d777bbe73f69cb18f83b6534bd1b7a087045",
			"standard-ja-d0f17a65b", 5035, "1e0deeb58b43dde8b4c80b9c18b6f56118d7019243cd1b1beb20e02ddaeba4ba"));

	private LegacyCcpmSampleCatalog() { }

	/**
	 * Looks only at an explicitly chosen regular file. May be called again to verify the
	 * exact same correction still applies after a user decision. No dialog or model is created.
	 */
	public static Optional<Correction> detect(Path selectedMpo) throws IOException {
		if (selectedMpo == null || !Files.isRegularFile(selectedMpo))
			return Optional.empty();
		long size = Files.size(selectedMpo);
		if (ALLOWED.stream().noneMatch(entry -> entry.oldSize == size))
			return Optional.empty();
		// A changed/growing file is never read beyond an allowed sample's small size.
		byte[] read;
		try (InputStream input = Files.newInputStream(selectedMpo)) {
			read = input.readNBytes((int) size + 1);
		}
		if (read.length != size)
			return Optional.empty();
		String digest = sha256(read);
		return ALLOWED.stream().filter(entry -> entry.oldSize == size && entry.oldSha.equals(digest)).findFirst();
	}

	private static String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		} catch (NoSuchAlgorithmException impossible) {
			throw new IllegalStateException("SHA-256 is required by Java", impossible);
		}
	}

	public static final class Correction {
		private final int oldSize;
		private final String oldSha;
		private final String resourceBaseName;
		private final int correctedSize;
		private final String correctedSha;

		private Correction(int oldSize, String oldSha, String resourceBaseName, int correctedSize, String correctedSha) {
			this.oldSize = oldSize;
			this.oldSha = oldSha;
			this.resourceBaseName = resourceBaseName;
			this.correctedSize = correctedSize;
			this.correctedSha = correctedSha;
		}

		// Source revalidation after a prompt compares Correction identity. Keep each original distinct.
		private Correction forOriginal(int size, String digest) {
			return new Correction(size, digest, resourceBaseName, correctedSize, correctedSha);
		}

		/**
		 * Returns a fresh stream for the ordinary MPO importer. The importer must validate
		 * the independent archive and its manifest as usual; never substitute content.xml
		 * under the source archive's manifest or discard any of its sidecars.
		 */
		public InputStream openCorrected() throws IOException {
			String resource = "legacy-ccpm/" + resourceBaseName + ".mpo";
			try (InputStream input = LegacyCcpmSampleCatalog.class.getResourceAsStream(resource)) {
				if (input != null) {
					byte[] bytes = input.readNBytes(correctedSize + 1);
					if (bytes.length == correctedSize && correctedSha.equals(sha256(bytes)))
						return new ByteArrayInputStream(bytes);
				}
			}
			throw new IOException("Verified corrected CCPM sample resource is unavailable: " + resourceBaseName);
		}
	}
}
