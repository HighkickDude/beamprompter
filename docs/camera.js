"use strict";

// Only the MediaStream goes to the encoder. The mirrored preview and script live in the DOM.
class SelfCamera {
  static get available() {
    return Boolean(navigator.mediaDevices?.getUserMedia && window.MediaRecorder);
  }

  constructor(video, onEnd, onError) {
    this.video = video;
    this.onEnd = onEnd;
    this.onError = onError;
    this.generation = 0;
  }

  async open() {
    const id = ++this.generation;
    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        audio: true,
        video: { facingMode: "user", width: { ideal: 1280 }, height: { ideal: 720 } }
      });
      // Edit or leaving the page can cancel the request while the permission prompt is up.
      if (id !== this.generation) {
        stream.getTracks().forEach(track => track.stop());
        return false;
      }
      this.video.srcObject = stream;
      for (const track of stream.getTracks()) {
        track.onended = () => {
          if (id !== this.generation) return;
          const message = "Camera or microphone disconnected.";
          if (this.recorder) this.stop(message);
          else this.fail(message);
        };
      }
      await this.video.play();
      return id === this.generation;
    } catch (error) {
      if (id === this.generation) {
        this.fail(error.name === "NotAllowedError"
          ? "Allow camera and microphone access in browser settings, then reopen the camera."
          : "Camera unavailable. Close other camera apps and try again.");
      }
      return false;
    }
  }

  fail(message) {
    this.release();
    this.onError(message);
  }

  release() {
    ++this.generation;
    this.video.srcObject?.getTracks().forEach(track => track.stop());
    this.video.srcObject = null;
  }

  start() {
    try {
      const stream = this.video.srcObject;
      const mimeType = ["video/mp4", "video/webm"].find(type => MediaRecorder.isTypeSupported?.(type));
      const recorder = new MediaRecorder(stream, mimeType ? { mimeType } : {});
      const chunks = [];
      this.problem = "";
      recorder.ondataavailable = event => {
        if (event.data.size) chunks.push(event.data);
      };
      recorder.onerror = () => { this.problem = "Recording was interrupted. Check the video before saving."; };
      // The final dataavailable event is asynchronous, even after stop().
      recorder.onstop = () => {
        this.recorder = null;
        this.release();
        if (!chunks.length) return this.onError("No video was captured. Please try a shorter take.");
        const type = (chunks[0].type || recorder.mimeType).split(";")[0];
        const stamp = new Date().toISOString().replace(/[:.]/g, "-");
        const name = "BeamPrompter-" + stamp + (type === "video/mp4" ? ".mp4" : ".webm");
        this.onEnd(new File(chunks, name, { type }), this.problem);
      };
      recorder.start(1000);
      this.recorder = recorder;
      return true;
    } catch {
      this.fail("This browser could not start recording. Try an up-to-date version of Safari or Chrome.");
      return false;
    }
  }

  stop(reason = "") {
    if (reason) this.problem = reason;
    if (this.recorder && this.recorder.state !== "inactive") this.recorder.stop();
    this.release();
  }
}
