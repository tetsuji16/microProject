/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

final class Mpp14Binary {
	private static final LocalDate EPOCH = LocalDate.of(1983, 12, 31);
	static final int MAGIC = 0xFADFADBA;

	private Mpp14Binary() {
	}

	static ByteBuffer buffer(int size) {
		return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
	}

	static byte[] text(String value) {
		return (value + "\0").getBytes(StandardCharsets.UTF_16LE);
	}

	static int timestamp(LocalDateTime value) {
		if (value == null) {
			return -1;
		}
		long days = ChronoUnit.DAYS.between(EPOCH, value.toLocalDate());
		if (days < 2 || days >= 65535) {
			throw new IllegalArgumentException("Date outside MPP14 range: " + value);
		}
		return ((int) days << 16) | (value.toLocalTime().toSecondOfDay() / 6);
	}

	static byte[] fixedMeta(int recordSize, int count, int dataSize) {
		ByteBuffer meta = buffer(Math.addExact(16, Math.multiplyExact(recordSize, count)));
		meta.putInt(MAGIC).putInt(4).putInt(count).putInt(Math.multiplyExact(count, dataSize));
		for (int i = 0; i < count; i++) {
			meta.putInt(16 + i * recordSize + 4, i * dataSize);
		}
		return meta.array();
	}
}
