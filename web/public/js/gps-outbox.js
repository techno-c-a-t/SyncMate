// One recorder per workout. Only a response for this exact HTTP request can
// release the head of the queue. Keep its ID and boundaries stable on retry.
export class GpsOutbox {
  points = [];
  pending = null;
  sending = null;
  offline = false;

  flush(send) {
    if (!this.sending) {
      this.sending = this.drain(send).finally(() => { this.sending = null; });
    }
    return this.sending;
  }

  async drain(send) {
    let lastAck;
    while (this.points.length) {
      this.pending ??= { id: crypto.randomUUID(), points: this.points.slice(0, 100) };
      const { id, points } = this.pending;
      const ack = await send(points, id);
      if (!Number.isInteger(ack?.acceptedCount) || !Number.isInteger(ack?.rejectedCount)
          || ack.acceptedCount + ack.rejectedCount !== points.length) {
        throw new Error('Нет подтверждения приёма GPS');
      }
      this.points.splice(0, points.length);
      this.pending = null;
      this.offline = false;
      lastAck = ack;
      if (ack.personalFinished) break;
    }
    return lastAck;
  }
}
