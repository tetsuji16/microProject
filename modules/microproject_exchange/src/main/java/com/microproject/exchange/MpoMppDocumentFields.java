/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.UUID;

import com.microproject.exchange.mpp.MppDocumentFields;
import com.microproject.model.task.Project;

/** Optional MPP document properties retained through an MPO save and reload. */
final class MpoMppDocumentFields {
	static final String ENTRY = "microproject/mpp-document-fields-v1.bin";
	private static final int MAX_BYTES = 1024 * 1024;

	private MpoMppDocumentFields() {}

	static byte[] capture(Project project) throws IOException {
		var f = MppDocumentFields.current(project);
		if (f == null) return null;
		var bytes = new ByteArrayOutputStream();
		try (var out = new DataOutputStream(bytes)) {
			out.writeInt(1);
			for (String value : new String[] { f.title(), f.author(), f.subject(), f.company(), f.keywords(),
					f.category(), f.template(), f.presentationFormat(), f.language(), f.contentType(),
					f.contentStatus(), f.documentVersion(), f.currencyCode(), f.currencySymbol(),
					f.currencyDigits() == null ? null : f.currencyDigits().toString(),
					f.fiscalMonth() == null ? null : f.fiscalMonth().toString(),
					f.start() == null ? null : f.start().toString(), f.guid() == null ? null : f.guid().toString() }) {
				out.writeBoolean(value != null);
				if (value != null) out.writeUTF(value);
			}
			out.writeBoolean(f.splitInProgressTasks());
			out.writeBoolean(f.honorConstraints());
		}
		if (bytes.size() > MAX_BYTES) throw new IOException("MPP document fields exceed MPO limit");
		return bytes.toByteArray();
	}

	static void restore(Project project, byte[] bytes) throws IOException {
		if (bytes == null) return;
		if (bytes.length > MAX_BYTES) throw new IOException("MPP document fields exceed MPO limit");
		try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
			if (in.readInt() != 1) throw new IOException("Unsupported MPP document fields version");
			String[] v = new String[18];
			for (int i = 0; i < v.length; i++) if (in.readBoolean()) v[i] = in.readUTF();
			var fields = new MppDocumentFields(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8],
				v[9], v[10], v[11], v[12], v[13], v[14] == null ? null : Integer.valueOf(v[14]),
				v[15] == null ? null : Integer.valueOf(v[15]), v[16] == null ? null : LocalDateTime.parse(v[16]),
				project.getStartDate(), v[17] == null ? null : UUID.fromString(v[17]),
				in.readBoolean(), in.readBoolean());
			if (in.read() != -1) throw new IOException("Trailing MPP document fields");
			fields.restore(project);
		} catch (IllegalArgumentException | java.time.DateTimeException invalid) {
			throw new IOException("Invalid MPP document fields", invalid);
		}
	}
}
