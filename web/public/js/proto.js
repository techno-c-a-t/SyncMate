// Minimal wire-format Protobuf encoder/decoder matching proto/telemetry.proto.
// Uses BigInt for 64-bit varints so epoch millisecond timestamps never lose precision.

const textDecoder = new TextDecoder();

class Writer {
  constructor() {
    this.bytes = [];
  }
  pushByte(b) {
    this.bytes.push(b & 0xff);
  }
  writeVarint(val) {
    let v = typeof val === 'bigint' ? val : BigInt(Math.trunc(val));
    if (v < 0n) v = BigInt.asUintN(64, v);
    while (v >= 0x80n) {
      this.pushByte(Number(v & 0x7fn) | 0x80);
      v >>= 7n;
    }
    this.pushByte(Number(v));
  }
  writeTag(field, wireType) {
    this.writeVarint((field << 3) | wireType);
  }
  writeDouble(val) {
    const buf = new ArrayBuffer(8);
    new DataView(buf).setFloat64(0, val, true);
    for (const b of new Uint8Array(buf)) this.pushByte(b);
  }
  writeFloat(val) {
    const buf = new ArrayBuffer(4);
    new DataView(buf).setFloat32(0, val, true);
    for (const b of new Uint8Array(buf)) this.pushByte(b);
  }
  writeBytes(uint8) {
    this.writeVarint(uint8.length);
    for (const b of uint8) this.pushByte(b);
  }
  toUint8Array() {
    return new Uint8Array(this.bytes);
  }
}

class Reader {
  constructor(buf) {
    this.u8 = buf instanceof Uint8Array ? buf : new Uint8Array(buf);
    this.view = new DataView(this.u8.buffer, this.u8.byteOffset, this.u8.byteLength);
    this.pos = 0;
  }
  eof() {
    return this.pos >= this.u8.length;
  }
  readVarintBig() {
    let res = 0n;
    let shift = 0n;
    while (this.pos < this.u8.length) {
      const b = BigInt(this.u8[this.pos++]);
      res |= (b & 0x7fn) << shift;
      if ((b & 0x80n) === 0n) return res;
      shift += 7n;
    }
    throw new Error('Truncated varint');
  }
  readInt() {
    return Number(BigInt.asIntN(64, this.readVarintBig()));
  }
  readBool() {
    return this.readVarintBig() !== 0n;
  }
  readDouble() {
    const v = this.view.getFloat64(this.pos, true);
    this.pos += 8;
    return v;
  }
  readFloat() {
    const v = this.view.getFloat32(this.pos, true);
    this.pos += 4;
    return v;
  }
  readBytes() {
    const len = Number(this.readVarintBig());
    const slice = this.u8.subarray(this.pos, this.pos + len);
    this.pos += len;
    return slice;
  }
  readString() {
    return textDecoder.decode(this.readBytes());
  }
  skip(wireType) {
    switch (wireType) {
      case 0: this.readVarintBig(); break;
      case 1: this.pos += 8; break;
      case 2: this.pos += Number(this.readVarintBig()); break;
      case 5: this.pos += 4; break;
      default: throw new Error('Unknown wire type ' + wireType);
    }
  }
}

export function encodeTelemetryPoint(p) {
  const w = new Writer();
  w.writeTag(1, 1); w.writeDouble(p.lat);
  w.writeTag(2, 1); w.writeDouble(p.lon);
  w.writeTag(3, 0); w.writeVarint(p.timestampMs ?? p.tsMs ?? Date.now());
  if (p.speedMps != null && Number.isFinite(p.speedMps)) {
    w.writeTag(4, 5); w.writeFloat(p.speedMps);
  }
  if (p.heartRate != null && Number.isFinite(p.heartRate)) {
    w.writeTag(5, 0); w.writeVarint(p.heartRate);
  }
  if (p.altitudeM != null && Number.isFinite(p.altitudeM)) {
    w.writeTag(6, 5); w.writeFloat(p.altitudeM);
  }
  if (p.steps != null && Number.isFinite(p.steps)) {
    w.writeTag(7, 0); w.writeVarint(p.steps);
  }
  if (p.accuracyM != null && Number.isFinite(p.accuracyM)) {
    w.writeTag(8, 5); w.writeFloat(p.accuracyM);
  }
  return w.toUint8Array();
}

export function encodeWsBatchEnvelope(schemaVersion, points) {
  const batchW = new Writer();
  batchW.writeTag(1, 0);
  batchW.writeVarint(schemaVersion);
  for (const p of points) {
    batchW.writeTag(2, 2);
    batchW.writeBytes(encodeTelemetryPoint(p));
  }
  const envW = new Writer();
  envW.writeTag(1, 2);
  envW.writeBytes(batchW.toUint8Array());
  return envW.toUint8Array();
}

export function encodeWsPingEnvelope(pingMs) {
  const w = new Writer();
  w.writeTag(2, 0);
  w.writeVarint(pingMs);
  return w.toUint8Array();
}

function decodeTrackCoord(bytes) {
  const r = new Reader(bytes);
  const out = { lat: 0, lon: 0, timestampMs: 0, altitudeM: null, breakBefore: false };
  while (!r.eof()) {
    const tag = Number(r.readVarintBig());
    const field = tag >>> 3;
    const wire = tag & 7;
    switch (field) {
      case 1: out.lat = r.readDouble(); break;
      case 2: out.lon = r.readDouble(); break;
      case 3: out.timestampMs = r.readInt(); break;
      case 4: out.altitudeM = r.readFloat(); break;
      case 5: out.breakBefore = r.readBool(); break;
      default: r.skip(wire);
    }
  }
  return out;
}

function decodeParticipantSnapshot(bytes) {
  const r = new Reader(bytes);
  const p = {
    userId: 0,
    username: '',
    displayName: '',
    avatarColor: '#22C55E',
    hasPosition: false,
    lastLat: null,
    lastLon: null,
    totalDistanceMeters: 0,
    currentSpeedMps: 0,
    avgSpeedMps: 0,
    lastHeartRate: null,
    acceptedPoints: 0,
    rejectedPoints: 0,
    lastPointAtMs: 0,
    track: [],
    elevationGainMeters: 0,
    elevationLossMeters: 0,
    caloriesBurned: 0,
    totalSteps: 0,
    cadenceSpm: 0,
    isPaused: false,
    personalFinished: false,
    personalFinishedAtMs: 0,
    activeDurationSec: 0,
    finishReason: '',
    weatherTempC: null,
    weatherWindMps: null,
    weatherCode: null,
    weatherSummary: '',
    suspiciousActivity: false
  };
  while (!r.eof()) {
    const tag = Number(r.readVarintBig());
    const field = tag >>> 3;
    const wire = tag & 7;
    switch (field) {
      case 1: p.userId = r.readInt(); break;
      case 2: p.username = r.readString(); break;
      case 3: p.displayName = r.readString(); break;
      case 4: p.avatarColor = r.readString() || '#22C55E'; break;
      case 5: p.hasPosition = r.readBool(); break;
      case 6: p.lastLat = r.readDouble(); break;
      case 7: p.lastLon = r.readDouble(); break;
      case 8: p.totalDistanceMeters = r.readDouble(); break;
      case 9: p.currentSpeedMps = r.readFloat(); break;
      case 10: p.avgSpeedMps = r.readFloat(); break;
      case 11: p.lastHeartRate = r.readInt(); break;
      case 12: p.acceptedPoints = r.readInt(); break;
      case 13: p.rejectedPoints = r.readInt(); break;
      case 14: p.lastPointAtMs = r.readInt(); break;
      case 15: p.track.push(decodeTrackCoord(r.readBytes())); break;
      case 16: p.elevationGainMeters = r.readDouble(); break;
      case 17: p.elevationLossMeters = r.readDouble(); break;
      case 18: p.caloriesBurned = r.readDouble(); break;
      case 19: p.totalSteps = r.readInt(); break;
      case 20: p.cadenceSpm = r.readInt(); break;
      case 21: p.isPaused = r.readBool(); break;
      case 22: p.personalFinished = r.readBool(); break;
      case 23: p.personalFinishedAtMs = r.readInt(); break;
      case 24: p.activeDurationSec = r.readInt(); break;
      case 25: p.finishReason = r.readString(); break;
      case 26: p.weatherTempC = r.readFloat(); break;
      case 27: p.weatherWindMps = r.readFloat(); break;
      case 28: p.weatherCode = r.readInt(); break;
      case 29: p.weatherSummary = r.readString(); break;
      case 30: p.suspiciousActivity = r.readBool(); break;
      default: r.skip(wire);
    }
  }
  return p;
}

function decodeRoomSnapshot(bytes) {
  const r = new Reader(bytes);
  const s = {
    roomId: 0,
    serverTimeMs: 0,
    broadcastIntervalSec: 2,
    roomStatus: 'WAITING',
    participants: [],
    roomMode: 'NORMAL',
    goalType: 'NONE',
    goalValue: 0,
    startedAtMs: 0,
    finishedAtMs: 0,
    activityType: 'RUNNING'
  };
  while (!r.eof()) {
    const tag = Number(r.readVarintBig());
    const field = tag >>> 3;
    const wire = tag & 7;
    switch (field) {
      case 1: s.roomId = r.readInt(); break;
      case 2: s.serverTimeMs = r.readInt(); break;
      case 3: s.broadcastIntervalSec = r.readInt(); break;
      case 4: s.roomStatus = r.readString(); break;
      case 5: s.participants.push(decodeParticipantSnapshot(r.readBytes())); break;
      case 6: s.roomMode = r.readString() || 'NORMAL'; break;
      case 7: s.goalType = r.readString() || 'NONE'; break;
      case 8: s.goalValue = r.readDouble(); break;
      case 9: s.startedAtMs = r.readInt(); break;
      case 10: s.finishedAtMs = r.readInt(); break;
      case 11: s.activityType = r.readString() || 'RUNNING'; break;
      default: r.skip(wire);
    }
  }
  return s;
}

function decodeTelemetryAck(bytes) {
  const r = new Reader(bytes);
  const a = {
    acceptedCount: 0,
    rejectedCount: 0,
    totalDistanceMeters: 0,
    currentSpeedMps: 0,
    avgSpeedMps: 0,
    lastHeartRate: null,
    elevationGainMeters: 0,
    caloriesBurned: 0,
    totalSteps: 0,
    personalFinished: false,
    finishReason: ''
  };
  while (!r.eof()) {
    const tag = Number(r.readVarintBig());
    const field = tag >>> 3;
    const wire = tag & 7;
    switch (field) {
      case 1: a.acceptedCount = r.readInt(); break;
      case 2: a.rejectedCount = r.readInt(); break;
      case 3: a.totalDistanceMeters = r.readDouble(); break;
      case 4: a.currentSpeedMps = r.readFloat(); break;
      case 5: a.avgSpeedMps = r.readFloat(); break;
      case 6: a.lastHeartRate = r.readInt(); break;
      case 7: a.elevationGainMeters = r.readDouble(); break;
      case 8: a.caloriesBurned = r.readDouble(); break;
      case 9: a.totalSteps = r.readInt(); break;
      case 10: a.personalFinished = r.readBool(); break;
      case 11: a.finishReason = r.readString(); break;
      default: r.skip(wire);
    }
  }
  return a;
}

function decodeWsError(bytes) {
  const r = new Reader(bytes);
  const err = { errorCode: '', message: '' };
  while (!r.eof()) {
    const tag = Number(r.readVarintBig());
    const field = tag >>> 3;
    const wire = tag & 7;
    switch (field) {
      case 1: err.errorCode = r.readString(); break;
      case 2: err.message = r.readString(); break;
      default: r.skip(wire);
    }
  }
  return err;
}

export function decodeWsServerEnvelope(buffer) {
  const r = new Reader(buffer);
  const msg = { type: 'unknown', payload: null };
  while (!r.eof()) {
    const tag = Number(r.readVarintBig());
    const field = tag >>> 3;
    const wire = tag & 7;
    switch (field) {
      case 1: msg.type = 'room_snapshot'; msg.payload = decodeRoomSnapshot(r.readBytes()); break;
      case 2: msg.type = 'telemetry_ack'; msg.payload = decodeTelemetryAck(r.readBytes()); break;
      case 3: msg.type = 'error'; msg.payload = decodeWsError(r.readBytes()); break;
      case 4: msg.type = 'pong_ms'; msg.payload = r.readInt(); break;
      case 5: msg.type = 'room_status'; msg.payload = r.readString(); break;
      default: r.skip(wire);
    }
  }
  return msg;
}
