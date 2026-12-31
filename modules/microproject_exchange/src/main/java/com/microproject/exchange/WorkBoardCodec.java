/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.exchange;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import com.microproject.model.task.WorkBoard;
import com.microproject.model.task.WorkBoard.Item;
import com.microproject.model.task.WorkBoard.Kind;

final class WorkBoardCodec {
	static final String ENTRY = "microproject/work-board-v1.bin";
	private static final int MAX_BYTES = 8 * 1024 * 1024;
	private static final int MAX_ITEMS = 100_000;

	private WorkBoardCodec() {}

	static byte[] encode(List<Item> items) throws IOException {
		if (items.isEmpty()) return null;
		if (items.size() > MAX_ITEMS) throw new IOException("Too many board items");
		var bytes = new ByteArrayOutputStream();
		try (var out = new DataOutputStream(bytes)) {
			out.writeInt(1);
			out.writeInt(items.size());
			for (var item : items) {
				out.writeUTF(item.kind().name());
				out.writeUTF(item.id());
				out.writeUTF(item.taskId());
				out.writeUTF(item.parentId());
				out.writeUTF(item.value());
				if (bytes.size() > MAX_BYTES) throw new IOException("Board too large");
			}
		}
		return bytes.toByteArray();
	}

	static List<Item> decode(byte[] data) throws IOException {
		if (data == null) return List.of();
		if (data.length > MAX_BYTES) throw new IOException("Board too large");
		try (var in = new DataInputStream(new ByteArrayInputStream(data))) {
			if (in.readInt() != 1) throw new IOException("Unsupported board version");
			int count = in.readInt();
			if (count < 0 || count > MAX_ITEMS) throw new IOException("Invalid board item count");
			var items = new ArrayList<Item>();
			for (int i = 0; i < count; i++) {
				items.add(new Item(Kind.valueOf(in.readUTF()), in.readUTF(), in.readUTF(),
						in.readUTF(), in.readUTF()));
			}
			if (in.read() != -1) throw new IOException("Trailing board data");
			var board = new WorkBoard();
			board.replace(items);
			return board.snapshot();
		} catch (IllegalArgumentException invalid) {
			throw new IOException("Invalid board item", invalid);
		}
	}
}
