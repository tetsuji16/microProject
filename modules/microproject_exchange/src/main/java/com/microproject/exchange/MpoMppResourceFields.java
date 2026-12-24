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
import java.util.LinkedHashMap;

import com.microproject.exchange.mpp.MppResourceFields;
import com.microproject.exchange.serialize.MPXConverter;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.Project;

/** Retain MPP resource codes and source types using the serialized resource identities. */
final class MpoMppResourceFields {
	static final String ENTRY = "microproject/mpp-resource-fields-v1.bin";
	private static final int MAX_BYTES = 1024 * 1024;

	private MpoMppResourceFields() {}

	static byte[] capture(Project project) throws IOException {
		if (!MppResourceFields.present(project)) return null;
		var values = MppResourceFields.snapshot(project, MPXConverter.exportedResourceIdentities(project));
		if (values.isEmpty()) return null;
		var bytes = new ByteArrayOutputStream();
		try (var out = new DataOutputStream(bytes)) {
			out.writeInt(1);
			out.writeInt(values.size());
			for (var entry : values.entrySet()) {
				var f = entry.getValue();
				out.writeLong(entry.getKey());
				for (String value : new String[] { f.code(), f.type() == null ? null : f.type().name(),
						f.label(), f.importedKind() == null ? null : f.importedKind().name() }) {
					out.writeBoolean(value != null);
					if (value != null) out.writeUTF(value);
				}
			}
		}
		if (bytes.size() > MAX_BYTES) throw new IOException("MPP resource fields exceed MPO limit");
		return bytes.toByteArray();
	}

	static void restore(Project project, byte[] bytes) throws IOException {
		if (bytes == null) return;
		if (bytes.length > MAX_BYTES) throw new IOException("MPP resource fields exceed MPO limit");
		try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
			if (in.readInt() != 1) throw new IOException("Unsupported MPP resource fields version");
			int count = in.readInt();
			if (count < 0 || count > 100000) throw new IOException("Invalid MPP resource count");
			var values = new LinkedHashMap<Long, MppResourceFields.Fields>();
			for (int i = 0; i < count; i++) {
				long id = in.readLong();
				String[] v = new String[4];
				for (int j = 0; j < v.length; j++) if (in.readBoolean()) v[j] = in.readUTF();
				var fields = new MppResourceFields.Fields(v[0], v[1] == null ? null : org.mpxj.ResourceType.valueOf(v[1]),
					v[2], v[3] == null ? null : ResourceType.Kind.valueOf(v[3]));
				if (id <= 0 || values.put(id, fields) != null) throw new IOException("Invalid MPP resource identity");
			}
			if (in.read() != -1) throw new IOException("Trailing MPP resource fields");
			MppResourceFields.restore(project, values);
		} catch (IllegalArgumentException invalid) {
			throw new IOException("Invalid MPP resource fields", invalid);
		}
	}
}
