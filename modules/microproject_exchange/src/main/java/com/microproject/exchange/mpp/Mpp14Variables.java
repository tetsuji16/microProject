/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.util.Map;

/** A table's offset index and length-prefixed records must be written together. */
final class Mpp14Variables {
	private final ByteArrayOutputStream index = new ByteArrayOutputStream();
	private final ByteArrayOutputStream data = new ByteArrayOutputStream();

	void text(int uid, int field, String value) {
		if (value != null) {
			add(uid, field, Mpp14Binary.text(value));
		}
	}

	void date(int uid, int field, LocalDateTime value) {
		if (value != null) {
			integer(uid, field, Mpp14Binary.timestamp(value));
		}
	}

	void integer(int uid, int field, int value) {
		add(uid, field, Mpp14Binary.buffer(4).putInt(value).array());
	}

	void number(int uid, int field, double value) {
		add(uid, field, Mpp14Binary.buffer(8).putDouble(Mpp14Binary.finite(value)).array());
	}

	void add(int uid, int field, byte[] value) {
		index.writeBytes(Mpp14Binary.buffer(12).putInt(uid).putInt(data.size()).putInt(field).array());
		data.writeBytes(Mpp14Binary.buffer(4).putInt(value.length).array());
		data.writeBytes(value);
	}

	void write(Map<String, byte[]> streams, String prefix) {
		byte[] meta = Mpp14Binary.buffer(24 + index.size()).putInt(Mpp14Binary.MAGIC).putInt(0)
			.putInt(index.size() / 12).putInt(0).putInt(0).putInt(data.size()).put(index.toByteArray()).array();
		streams.put(prefix + "VarMeta", meta);
		streams.put(prefix + "Var2Data", data.toByteArray());
	}
}
