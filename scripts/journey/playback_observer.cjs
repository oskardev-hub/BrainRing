'use strict';
// This function runs in Chromium. A "playing" event can also mean recovery
// from buffering or a forward seek. Count distinct node/source starts and
// backward jumps, not native events; there are no private strings in stats.
function observePlayback() {
  const tracked = new WeakMap();
  window.playbacks = [];
  window.playbackStats = { events: 0, rewinds: 0, starts: [] };
  const inspect = event => {
    const v = event.target;
    if (v.tagName !== 'VIDEO' || !v.isConnected || !v.currentSrc) return;
    let run = tracked.get(v);
    if (event.type === 'playing') {
      playbackStats.events++;
      if (!run || run.src !== v.currentSrc) {
        run = { src: v.currentSrc, at: v.currentTime };
        tracked.set(v, run);
        playbacks.push(v.currentSrc);
        playbackStats.starts.push(v.currentTime);
      }
    }
    if (!run || run.src !== v.currentSrc) return;
    // A video frame's clock can jitter. A backward seek of more than 100ms
    // is a replay, including on a reused element with the same Blob URL.
    if (v.currentTime + .1 < run.at) {
      playbackStats.rewinds++;
      run.at = v.currentTime;
    } else run.at = Math.max(run.at, v.currentTime);
  };
  for (const type of ['playing','timeupdate','seeking']) document.addEventListener(type, inspect, true);
}
module.exports = { observePlayback };
