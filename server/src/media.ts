import { randomUUID } from "node:crypto";
import { mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { join } from "node:path";

export type MediaKind = "image" | "voice";

export const IMAGE_TYPES = ["image/jpeg", "image/png", "image/webp"] as const;
export const VOICE_TYPES = ["audio/mp4", "audio/aac", "audio/mpeg", "audio/ogg", "audio/webm", "audio/3gpp"] as const;

export interface MediaRecord {
  id: string;
  roomId: string;
  owner: string;
  members: readonly [string, string];
  kind: MediaKind;
  contentType: string;
  sizeBytes: number;
  createdAt: number;
}

export function isMediaKind(v: unknown): v is MediaKind {
  return v === "image" || v === "voice";
}

export function allowedType(kind: MediaKind, contentType: string): boolean {
  const list: readonly string[] = kind === "image" ? IMAGE_TYPES : VOICE_TYPES;
  return list.includes(contentType);
}

/** Checks the first bytes so a voice note can't be uploaded as an "image" (and vice versa). */
export function looksLike(kind: MediaKind, buf: Buffer): boolean {
  if (buf.length < 12) return false;
  if (kind === "image") {
    const jpeg = buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff;
    const png = buf.subarray(0, 8).equals(Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]));
    const webp = buf.subarray(0, 4).toString("latin1") === "RIFF" && buf.subarray(8, 12).toString("latin1") === "WEBP";
    return jpeg || png || webp;
  }
  const mp4 = buf.subarray(4, 8).toString("latin1") === "ftyp"; // .m4a / .3gp
  const adts = buf[0] === 0xff && (buf[1]! & 0xf6) === 0xf0; // raw AAC
  const mp3 = buf.subarray(0, 3).toString("latin1") === "ID3" || (buf[0] === 0xff && (buf[1]! & 0xe0) === 0xe0);
  const ogg = buf.subarray(0, 4).toString("latin1") === "OggS";
  const webm = buf[0] === 0x1a && buf[1] === 0x45 && buf[2] === 0xdf && buf[3] === 0xa3;
  return mp4 || adts || mp3 || ogg || webm;
}

/**
 * Photos and voice notes shared inside a session. Files live on disk only while the session
 * lasts (plus a short grace period so the last download can finish), and only the two people
 * in that session can fetch them. Nothing is kept after that.
 */
export class MediaStore {
  private readonly dir: string;
  private readonly records = new Map<string, MediaRecord>();
  private readonly byRoom = new Map<string, Set<string>>();

  constructor(dir: string) {
    this.dir = dir;
    // Anything left from a previous run belongs to sessions that no longer exist.
    rmSync(dir, { recursive: true, force: true });
    mkdirSync(dir, { recursive: true });
  }

  save(input: { roomId: string; owner: string; members: readonly [string, string]; kind: MediaKind; contentType: string; data: Buffer }, now = Date.now()): MediaRecord {
    const id = randomUUID();
    writeFileSync(join(this.dir, id), input.data);
    const rec: MediaRecord = {
      id,
      roomId: input.roomId,
      owner: input.owner,
      members: input.members,
      kind: input.kind,
      contentType: input.contentType,
      sizeBytes: input.data.length,
      createdAt: now,
    };
    this.records.set(id, rec);
    let set = this.byRoom.get(input.roomId);
    if (!set) this.byRoom.set(input.roomId, (set = new Set()));
    set.add(id);
    return rec;
  }

  get(id: string): MediaRecord | null {
    return this.records.get(id) ?? null;
  }

  read(id: string): Buffer | null {
    if (!this.records.has(id)) return null;
    try {
      return readFileSync(join(this.dir, id));
    } catch {
      return null;
    }
  }

  deleteRoom(roomId: string): void {
    const ids = this.byRoom.get(roomId);
    if (!ids) return;
    this.byRoom.delete(roomId);
    for (const id of ids) {
      this.records.delete(id);
      rmSync(join(this.dir, id), { force: true });
    }
  }

  get count(): number {
    return this.records.size;
  }
}
