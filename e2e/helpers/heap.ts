import type { Page } from "@playwright/test";

/**
 * Whether anything in the JavaScript memory of `page` holds `text`: a snapshot of its heap, taken
 * after collecting what nothing refers to any more, as the browser's developer tools take one. It
 * holds every string that the page still keeps, wherever it keeps it: in a module's variables, in a
 * closure, in a cache.
 */
export async function heapHolds(page: Page, text: string): Promise<boolean> {
  const cdp = await page.context().newCDPSession(page);
  try {
    const chunks: string[] = [];
    cdp.on("HeapProfiler.addHeapSnapshotChunk", ({ chunk }) => {
      chunks.push(chunk);
    });
    await cdp.send("HeapProfiler.enable");
    await cdp.send("HeapProfiler.collectGarbage");
    await cdp.send("HeapProfiler.takeHeapSnapshot", { reportProgress: false });
    return chunks.join("").includes(text);
  } finally {
    await cdp.detach();
  }
}

/**
 * The length-delimited field `field` of a protobuf message, such as a nested message or a string,
 * or undefined when the message has none.
 */
export function protobufField(
  message: Buffer,
  field: number,
): Buffer | undefined {
  let offset = 0;
  const varint = () => {
    let value = 0;
    let shift = 0;
    for (;;) {
      const byte = message.readUInt8(offset++);
      value += (byte & 0x7f) * 2 ** shift;
      shift += 7;
      if ((byte & 0x80) === 0) {
        return value;
      }
    }
  };
  while (offset < message.length) {
    const key = varint();
    const type = key % 8;
    if (type === 0) {
      varint();
    } else if (type === 1) {
      offset += 8;
    } else if (type === 5) {
      offset += 4;
    } else if (type === 2) {
      const length = varint();
      if (Math.floor(key / 8) === field) {
        return message.subarray(offset, offset + length);
      }
      offset += length;
    } else {
      throw new Error(`Unexpected wire type ${type}`);
    }
  }
  return undefined;
}
