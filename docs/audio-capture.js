// iOS Safari & cross-browser 16kHz Int16 PCM microphone capturer
// Includes software RMS AGC + tanh soft limiter, 10s ring buffer, and WakeLock keep-awake.

const TARGET_SAMPLE_RATE = 16000;
const FRAME_SAMPLES_100MS = 1600; // 100ms at 16kHz = 3200 bytes
const RING_BUFFER_BYTES = TARGET_SAMPLE_RATE * 2 * 10; // 10 seconds
const NOISE_FLOOR_RMS = 0.008;
const MAX_SW_GAIN = 4.5;

export class BrowserAudioCapturer {
  constructor({ onFrame, onError }) {
    this.onFrame = onFrame;
    this.onError = onError;
    this.agcEnabled = true;
    this.isPaused = false;
    this.softwareGain = 1.0;

    this.stream = null;
    this.audioCtx = null;
    this.sourceNode = null;
    this.processorNode = null;
    this.zeroGainNode = null;
    this.workletUrl = null;

    this.pendingSamples = [];
    this.resamplePos = 0;
    this.prevSample = 0;
    this.hasPrevSample = false;
    this.ringBuffer = new Uint8Array(RING_BUFFER_BYTES);
    this.ringWritePos = 0;
    this.ringFilled = false;
    this.wakeLock = null;
    this.running = false;

    this._onVisibility = () => {
      if (document.visibilityState === "visible" && this.running) {
        if (this.audioCtx && this.audioCtx.state !== "running") {
          this.audioCtx.resume().catch(() => {});
        }
        if (this._wantWakeLock) {
          this._acquireWakeLock();
        }
      }
    };
    this._wantWakeLock = true;
  }

  clearUnsentBuffer() {
    this.ringWritePos = 0;
    this.ringFilled = false;
  }

  bufferUnsentFrame(arrayBuffer) {
    if (!arrayBuffer || arrayBuffer.byteLength === 0) return;
    this._appendRing(new Uint8Array(arrayBuffer));
  }

  drainUnsentAudio() {
    const avail = this.ringFilled ? this.ringBuffer.length : this.ringWritePos;
    if (avail === 0) return new ArrayBuffer(0);
    const out = new Uint8Array(avail);
    const start = this.ringFilled ? this.ringWritePos : 0;
    const first = Math.min(avail, this.ringBuffer.length - start);
    out.set(this.ringBuffer.subarray(start, start + first), 0);
    if (first < avail) {
      out.set(this.ringBuffer.subarray(0, avail - first), first);
    }
    this.ringWritePos = 0;
    this.ringFilled = false;
    return out.buffer;
  }

  _appendRing(uint8) {
    let offset = 0;
    let remaining = uint8.length;
    while (remaining > 0) {
      const space = this.ringBuffer.length - this.ringWritePos;
      const copyLen = Math.min(space, remaining);
      this.ringBuffer.set(uint8.subarray(offset, offset + copyLen), this.ringWritePos);
      this.ringWritePos += copyLen;
      if (this.ringWritePos >= this.ringBuffer.length) {
        this.ringWritePos = 0;
        this.ringFilled = true;
      }
      offset += copyLen;
      remaining -= copyLen;
    }
  }

  async start(keepScreenAwake = true) {
    this._wantWakeLock = keepScreenAwake;
    if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
      throw new Error("当前浏览器不支持麦克风采集，请使用 Safari 或 Chrome 并通过 HTTPS 访问");
    }

    // Create/resume AudioContext synchronously inside user gesture for iOS Safari
    const AudioCtx = window.AudioContext || window.webkitAudioContext;
    if (!AudioCtx) {
      throw new Error("浏览器不支持 Web Audio API");
    }
    this.audioCtx = new AudioCtx();
    this._onAudioStateChange = () => {
      if (this.running && document.visibilityState === "visible" && this.audioCtx && this.audioCtx.state !== "running") {
        this.audioCtx.resume().catch(() => {});
      }
    };
    this.audioCtx.addEventListener("statechange", this._onAudioStateChange);
    if (this.audioCtx.state !== "running") {
      await this.audioCtx.resume().catch(() => {});
    }

    try {
      this.stream = await navigator.mediaDevices.getUserMedia({
        audio: {
          echoCancellation: true,
          noiseSuppression: true,
          autoGainControl: this.agcEnabled,
          channelCount: 1,
        },
        video: false,
      });
      this.stream.getAudioTracks().forEach((track) => {
        track.onended = () => {
          if (this.running) {
            this.onError?.("麦克风采集被系统中断，请点击结束保存后重新开始");
          }
        };
      });
    } catch (err) {
      await this.stop();
      throw new Error(
        err.name === "NotAllowedError"
          ? "麦克风权限被拒绝，请在 iPhone 设置 → Safari → 麦克风 中允许访问"
          : `无法打开麦克风：${err.message}`
      );
    }

    if (this.audioCtx.state !== "running") {
      await this.audioCtx.resume().catch(() => {});
    }

    this.running = true;
    this.pendingSamples = [];
    this.resamplePos = 0;
    this.prevSample = 0;
    this.hasPrevSample = false;
    this.softwareGain = 1.0;
    this.clearUnsentBuffer();

    const inputRate = this.audioCtx.sampleRate;
    this.sourceNode = this.audioCtx.createMediaStreamSource(this.stream);
    // Mute output path so speaker never feeds back
    this.zeroGainNode = this.audioCtx.createGain();
    this.zeroGainNode.gain.value = 0;

    let workletReady = false;
    if (this.audioCtx.audioWorklet) {
      try {
        const workletCode = `
          class PcmCaptureProcessor extends AudioWorkletProcessor {
            process(inputs) {
              const ch = inputs[0]?.[0];
              if (ch && ch.length) {
                this.port.postMessage(ch.slice(0));
              }
              return true;
            }
          }
          registerProcessor('arcflow-pcm-processor', PcmCaptureProcessor);
        `;
        const blob = new Blob([workletCode], { type: "application/javascript" });
        this.workletUrl = URL.createObjectURL(blob);
        await this.audioCtx.audioWorklet.addModule(this.workletUrl);
        this.processorNode = new AudioWorkletNode(this.audioCtx, "arcflow-pcm-processor");
        this.processorNode.port.onmessage = (ev) => this._handleFloatSamples(ev.data, inputRate);
        workletReady = true;
      } catch {
        workletReady = false;
      }
    }

    if (!workletReady) {
      // Fallback for older iOS Safari builds
      const proc = this.audioCtx.createScriptProcessor(4096, 1, 1);
      proc.onaudioprocess = (ev) => {
        const ch = ev.inputBuffer.getChannelData(0);
        this._handleFloatSamples(ch, inputRate);
      };
      this.processorNode = proc;
    }

    this.sourceNode.connect(this.processorNode);
    this.processorNode.connect(this.zeroGainNode);
    this.zeroGainNode.connect(this.audioCtx.destination);

    document.addEventListener("visibilitychange", this._onVisibility);
    if (keepScreenAwake) {
      await this._acquireWakeLock();
    }
  }

  _handleFloatSamples(floatSamples, inputRate) {
    if (!this.running) return;
    if (this.isPaused) {
      this.resamplePos = 0;
      this.hasPrevSample = false;
      this.onFrame(null, 0);
      return;
    }

    const n = floatSamples.length;
    if (n === 0) return;

    // Continuous fractional-phase linear resampling across callbacks (no per-chunk sample drop)
    if (inputRate === TARGET_SAMPLE_RATE) {
      for (let i = 0; i < n; i++) this.pendingSamples.push(floatSamples[i]);
    } else {
      const ratio = inputRate / TARGET_SAMPLE_RATE;
      let pos = this.hasPrevSample ? this.resamplePos : 0;
      while (pos < n - 1) {
        const i0 = Math.floor(pos);
        const frac = pos - i0;
        const s0 = i0 < 0 ? this.prevSample : floatSamples[i0];
        const s1 = floatSamples[i0 + 1];
        this.pendingSamples.push(s0 + (s1 - s0) * frac);
        pos += ratio;
      }
      this.prevSample = floatSamples[n - 1];
      this.hasPrevSample = true;
      this.resamplePos = pos - n;
    }

    while (this.pendingSamples.length >= FRAME_SAMPLES_100MS) {
      const chunk = this.pendingSamples.splice(0, FRAME_SAMPLES_100MS);
      this._emitPcmFrame(chunk);
    }
  }

  _emitPcmFrame(samples) {
    const n = samples.length;
    let sumSq = 0;
    for (let i = 0; i < n; i++) sumSq += samples[i] * samples[i];
    const rawRms = Math.sqrt(sumSq / n);

    if (this.agcEnabled && rawRms > NOISE_FLOOR_RMS) {
      const desired = Math.min(MAX_SW_GAIN, Math.max(1.0, 0.14 / rawRms));
      const alpha = desired < this.softwareGain ? 0.35 : 0.08;
      this.softwareGain += (desired - this.softwareGain) * alpha;
    } else if (!this.agcEnabled) {
      this.softwareGain = 1.0;
    }

    const gain = this.softwareGain;
    const pcm = new Int16Array(n);
    let outSumSq = 0;
    for (let i = 0; i < n; i++) {
      let v = samples[i] * gain;
      if (Math.abs(v) > 0.85) v = Math.tanh(v);
      v = Math.max(-1, Math.min(1, v));
      pcm[i] = v < 0 ? v * 32768 : v * 32767;
      outSumSq += v * v;
    }

    const outRms = Math.min(1, Math.sqrt(outSumSq / n) * 3.2);
    this.onFrame(pcm.buffer, outRms);
  }

  async setWakeLockEnabled(enabled) {
    this._wantWakeLock = enabled;
    if (enabled && this.running) {
      await this._acquireWakeLock();
    } else {
      await this._releaseWakeLock();
    }
  }

  async _acquireWakeLock() {
    if (!("wakeLock" in navigator) || this.wakeLock) return;
    try {
      this.wakeLock = await navigator.wakeLock.request("screen");
      this.wakeLock.addEventListener("release", () => {
        this.wakeLock = null;
      });
    } catch {}
  }

  async _releaseWakeLock() {
    try {
      if (this.wakeLock) await this.wakeLock.release();
    } catch {}
    this.wakeLock = null;
  }

  async stop() {
    this.running = false;
    document.removeEventListener("visibilitychange", this._onVisibility);
    await this._releaseWakeLock();
    try { this.processorNode?.disconnect(); } catch {}
    try { this.sourceNode?.disconnect(); } catch {}
    try { this.zeroGainNode?.disconnect(); } catch {}
    this.processorNode = null;
    this.sourceNode = null;
    this.zeroGainNode = null;
    if (this.workletUrl) {
      try { URL.revokeObjectURL(this.workletUrl); } catch {}
      this.workletUrl = null;
    }
    if (this.stream) {
      this.stream.getTracks().forEach((t) => {
        t.onended = null;
        try { t.stop(); } catch {}
      });
      this.stream = null;
    }
    if (this.audioCtx) {
      if (this._onAudioStateChange) {
        this.audioCtx.removeEventListener("statechange", this._onAudioStateChange);
        this._onAudioStateChange = null;
      }
      try { await this.audioCtx.close(); } catch {}
      this.audioCtx = null;
    }
    this.pendingSamples = [];
    this.resamplePos = 0;
    this.prevSample = 0;
    this.hasPrevSample = false;
  }
}
