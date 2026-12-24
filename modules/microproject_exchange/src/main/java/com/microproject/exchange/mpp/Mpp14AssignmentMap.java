/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.ByteArrayOutputStream;

/** 28-byte field definitions for the fixed and variable assignment records we emit. */
final class Mpp14AssignmentMap {
	private static final int DATE = 0x40013;
	private static final int AMOUNT = 0x80065;
	private final ByteArrayOutputStream records = new ByteArrayOutputStream();
	private int variableIndex = 512;

	private Mpp14AssignmentMap() {
	}

	static byte[] encode() {
		var map = new Mpp14AssignmentMap();
		for (int field = 0; field < 3; field++) map.fixed(field, field * 4, 0x40003);
		map.fixed(20, 12, DATE);
		map.fixed(21, 16, DATE);
		map.fixed(24, 20, DATE); // Resume is the origin of remaining-work blocks.
		map.fixed(264, 24, DATE);
		map.fixed(55, 28, 0x20002);
		map.fixed(145, 30, 0x40003);
		map.fixed(80, 34, 0x20002);
		map.fixed(270, 44, 0x20002);
		map.fixed(7, 46, 0x80066);
		int offset = 54;
		for (int key : new int[] {8, 10, 11, 12, 26, 28, 29}) {
			map.fixed(key, offset, AMOUNT);
			offset += 8;
		}
		for (int key : new int[] {9, 13, 14, 30, 31}) map.variable(key, AMOUNT);
		map.variable(51, 29);
		map.variable(49, 29);
		map.variable(50, 29);
		for (int i = 1; i <= 30; i++) map.variable(i <= 10 ? 87 + i : 207 + i, 0x2000008);
		for (int slot = 0; slot <= 10; slot++) {
			int work = slot == 0 ? 16 : 280 + slot * 9;
			int start = slot == 0 ? 146 : work + 6;
			map.variable(work, AMOUNT);
			map.variable(slot == 0 ? 32 : work + 1, AMOUNT);
			map.variable(start, DATE);
			map.variable(start + 1, DATE);
		}
		return map.records.toByteArray();
	}

	private void fixed(int key, int offset, int type) {
		record(key, offset, 0, 10, 40, type);
	}

	private void variable(int key, int type) {
		boolean binary = type == 29;
		boolean text = type == 0x2000008;
		record(key, -1, variableIndex++, binary || text ? 4 : 6, binary ? 4298 : text ? 202 : 232, type);
	}

	private void record(int key, int offset, int index, int location, int flags, int type) {
		records.writeBytes(Mpp14Binary.buffer(28).putInt(0).putShort((short) offset).putShort((short) index)
			.putInt(location).putInt(0x0f400000 | key).putInt(flags).putInt(type).putInt(0).array());
	}
}
