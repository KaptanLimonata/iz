//! Iz UI sound generator.
//!
//! Every sound of the İz design (direction Takımyıldız) is synthesised here from code: no samples, no
//! external crates, no clock. Each sound has its own PRNG seeded from its name, so running the
//! program twice writes byte-identical WAV files.
//!
//! Usage: `iz-sound <out_root>` writes `<out_root>/<direction>/sounds/<name>.wav`
//! (44.1 kHz, 16-bit, stereo) and prints one line per file.

use std::f32::consts::PI;
use std::fs;
use std::io::Write;
use std::path::Path;

const SR: usize = 44_100;
const SRF: f32 = SR as f32;

// ---------------------------------------------------------------- deterministic randomness

struct Rng(u64);

impl Rng {
    fn from_name(name: &str) -> Rng {
        // FNV-1a over the name; never zero.
        let mut h: u64 = 0xcbf2_9ce4_8422_2325;
        for b in name.bytes() {
            h ^= b as u64;
            h = h.wrapping_mul(0x0000_0100_0000_01b3);
        }
        Rng(h | 1)
    }
    fn next_u64(&mut self) -> u64 {
        // xorshift64*
        let mut x = self.0;
        x ^= x >> 12;
        x ^= x << 25;
        x ^= x >> 27;
        self.0 = x;
        x.wrapping_mul(0x2545_f491_4f6c_dd1d)
    }
    /// Uniform in [0, 1).
    fn unit(&mut self) -> f32 {
        (self.next_u64() >> 40) as f32 / (1u64 << 24) as f32
    }
    /// Uniform in [-1, 1).
    fn bi(&mut self) -> f32 {
        self.unit() * 2.0 - 1.0
    }
    fn range(&mut self, a: f32, b: f32) -> f32 {
        a + (b - a) * self.unit()
    }
}

// ---------------------------------------------------------------- stereo buffer and voices

fn midi(n: f32) -> f32 {
    440.0 * 2f32.powf((n - 69.0) / 12.0)
}

struct St {
    l: Vec<f32>,
    r: Vec<f32>,
}

impl St {
    fn new(seconds: f32) -> St {
        let n = (seconds * SRF) as usize;
        St { l: vec![0.0; n], r: vec![0.0; n] }
    }
    fn len(&self) -> usize {
        self.l.len()
    }
    /// Constant-power pan: -1 left, 0 centre, 1 right.
    fn put(&mut self, i: usize, v: f32, pan: f32) {
        if i >= self.len() {
            return;
        }
        let a = (pan.clamp(-1.0, 1.0) + 1.0) * PI / 4.0;
        self.l[i] += v * a.cos();
        self.r[i] += v * a.sin();
    }
}

/// Attack (raised sine) then exponential decay with time constant `decay` seconds.
fn env(t: f32, attack: f32, decay: f32) -> f32 {
    if t < 0.0 {
        0.0
    } else if t < attack {
        0.5 - 0.5 * (PI * t / attack).cos()
    } else {
        (-(t - attack) / decay).exp()
    }
}

/// Length after which an envelope is below -80 dB.
fn env_len(attack: f32, decay: f32) -> f32 {
    attack + decay * 9.2
}

/// Sine with optional exponential glide from `f0` to `f1` over `glide` seconds.
fn sine(b: &mut St, at: f32, f0: f32, f1: f32, glide: f32, amp: f32, attack: f32, decay: f32, pan: f32) {
    let start = (at * SRF) as usize;
    let n = (env_len(attack, decay) * SRF) as usize;
    let mut ph = 0.0f32;
    for k in 0..n {
        let t = k as f32 / SRF;
        let g = if glide > 0.0 { (t / glide).min(1.0) } else { 1.0 };
        let f = f0 * (f1 / f0).powf(g);
        ph += 2.0 * PI * f / SRF;
        if ph > 2.0 * PI {
            ph -= 2.0 * PI;
        }
        b.put(start + k, amp * env(t, attack, decay) * ph.sin(), pan);
    }
}

/// Struck bell or glass: inharmonic partials (ratio, relative amplitude, relative decay).
fn bell(b: &mut St, at: f32, f: f32, amp: f32, attack: f32, decay: f32, partials: &[(f32, f32, f32)], pan: f32) {
    for &(ratio, a, d) in partials {
        let fr = f * ratio;
        if fr < SRF * 0.45 {
            sine(b, at, fr, fr, 0.0, amp * a, attack, decay * d, pan);
        }
    }
}

const GLASS: [(f32, f32, f32); 5] = [(1.0, 1.0, 1.0), (2.756, 0.38, 0.55), (5.404, 0.16, 0.3), (8.933, 0.06, 0.18), (0.5, 0.12, 1.4)];
const SOFT_BELL: [(f32, f32, f32); 4] = [(1.0, 1.0, 1.0), (2.0, 0.22, 0.6), (3.01, 0.08, 0.4), (4.17, 0.04, 0.25)];

/// Two-operator FM: carrier `fc`, modulator `fc * ratio`, index decaying with the envelope.
fn fm(b: &mut St, at: f32, fc: f32, ratio: f32, index: f32, amp: f32, attack: f32, decay: f32, pan: f32) {
    let start = (at * SRF) as usize;
    let n = (env_len(attack, decay) * SRF) as usize;
    let (mut pc, mut pm) = (0.0f32, 0.0f32);
    for k in 0..n {
        let t = k as f32 / SRF;
        let e = env(t, attack, decay);
        pm += 2.0 * PI * fc * ratio / SRF;
        pc += 2.0 * PI * fc / SRF;
        let v = (pc + index * e * pm.sin()).sin();
        b.put(start + k, amp * e * v, pan);
        if pc > 2.0 * PI * 64.0 {
            pc -= 2.0 * PI * 64.0;
        }
        if pm > 2.0 * PI * 64.0 {
            pm -= 2.0 * PI * 64.0;
        }
    }
}

/// Tiny high sine grains scattered in time and stereo (star dust).
fn sparkle(b: &mut St, rng: &mut Rng, at: f32, span: f32, count: usize, amp: f32, lo: f32, hi: f32) {
    for _ in 0..count {
        let t = at + span * rng.unit().powf(1.6);
        let f = rng.range(lo, hi);
        let a = amp * rng.range(0.3, 1.0);
        sine(b, t, f, f, 0.0, a, 0.002, rng.range(0.03, 0.12), rng.bi());
    }
}

// ---------------------------------------------------------------- space: reverb

/// Eight-line feedback delay network with a Hadamard mix, per-line damping and a pre-delay.
/// `rt60` is the decay time in seconds, `damp` the low-pass coefficient inside the loop
/// (0 dark .. 1 bright), `size` scales the delay lengths.
struct Reverb {
    rt60: f32,
    damp: f32,
    size: f32,
    predelay: f32,
    wet: f32,
    dry: f32,
}

fn reverb(b: &St, p: &Reverb) -> St {
    const BASE: [usize; 8] = [1427, 1663, 1913, 2203, 2477, 2791, 3121, 3469];
    let lens: Vec<usize> = BASE.iter().map(|&l| ((l as f32) * p.size) as usize).collect();
    let gains: Vec<f32> = lens.iter().map(|&l| 10f32.powf(-3.0 * l as f32 / (SRF * p.rt60))).collect();
    let mut lines: Vec<Vec<f32>> = lens.iter().map(|&l| vec![0.0; l]).collect();
    let mut idx = [0usize; 8];
    let mut damp_state = [0.0f32; 8];
    let pre = (p.predelay * SRF) as usize + 1;
    let mut pre_buf = vec![0.0f32; pre];
    let mut pi = 0;
    let tail = (p.rt60 * 1.1 * SRF) as usize;
    let n = b.len() + tail;
    let mut out = St { l: vec![0.0; n], r: vec![0.0; n] };
    let sign_l = [1.0f32, -1.0, 1.0, -1.0, 1.0, -1.0, 1.0, -1.0];
    let sign_r = [1.0f32, 1.0, -1.0, -1.0, 1.0, 1.0, -1.0, -1.0];
    for k in 0..n {
        let (xl, xr) = if k < b.len() { (b.l[k], b.r[k]) } else { (0.0, 0.0) };
        let delayed = pre_buf[pi];
        pre_buf[pi] = (xl + xr) * 0.5;
        pi = (pi + 1) % pre;
        let mut o = [0.0f32; 8];
        for j in 0..8 {
            let v = lines[j][idx[j]];
            damp_state[j] += p.damp * (v - damp_state[j]);
            o[j] = damp_state[j] * gains[j];
        }
        // Fast Walsh-Hadamard transform, normalised.
        let mut h = o;
        let mut step = 1;
        while step < 8 {
            let mut i = 0;
            while i < 8 {
                for j in i..i + step {
                    let (a, c) = (h[j], h[j + step]);
                    h[j] = a + c;
                    h[j + step] = a - c;
                }
                i += step * 2;
            }
            step *= 2;
        }
        let norm = 1.0 / (8f32).sqrt();
        let (mut wl, mut wr) = (0.0f32, 0.0f32);
        for j in 0..8 {
            lines[j][idx[j]] = delayed * 0.35 + h[j] * norm;
            idx[j] = (idx[j] + 1) % lens[j];
            wl += o[j] * sign_l[j];
            wr += o[j] * sign_r[j];
        }
        out.l[k] = xl * p.dry + wl * p.wet * 0.5;
        out.r[k] = xr * p.dry + wr * p.wet * 0.5;
    }
    out
}

// ---------------------------------------------------------------- finishing and WAV

/// Trims the silent tail (below -60 dBFS, or 40 dB under the peak if that is lower), fades the last 30 ms, scales the peak to `peak_db` dBFS.
fn finish(mut b: St, peak_db: f32) -> St {
    let peak = b.l.iter().chain(b.r.iter()).fold(0.0f32, |m, v| m.max(v.abs()));
    let target = 10f32.powf(peak_db / 20.0);
    let g = if peak > 0.0 { target / peak } else { 1.0 };
    let floor = 10f32.powf((-60f32).min(peak_db - 40.0) / 20.0);
    let mut end = b.len();
    while end > 1 && (b.l[end - 1] * g).abs() < floor && (b.r[end - 1] * g).abs() < floor {
        end -= 1;
    }
    b.l.truncate(end);
    b.r.truncate(end);
    let fade = ((0.03 * SRF) as usize).min(end);
    for k in 0..end {
        let mut gg = g;
        if k + fade >= end {
            gg *= (end - k) as f32 / fade as f32;
        }
        b.l[k] *= gg;
        b.r[k] *= gg;
    }
    b
}

fn write_wav(path: &Path, b: &St, rng: &mut Rng) -> std::io::Result<u64> {
    let frames = b.len() as u32;
    let data_len = frames * 4;
    let mut v: Vec<u8> = Vec::with_capacity(44 + data_len as usize);
    v.extend_from_slice(b"RIFF");
    v.extend_from_slice(&(36 + data_len).to_le_bytes());
    v.extend_from_slice(b"WAVEfmt ");
    v.extend_from_slice(&16u32.to_le_bytes());
    v.extend_from_slice(&1u16.to_le_bytes()); // PCM
    v.extend_from_slice(&2u16.to_le_bytes()); // stereo
    v.extend_from_slice(&(SR as u32).to_le_bytes());
    v.extend_from_slice(&((SR * 4) as u32).to_le_bytes());
    v.extend_from_slice(&4u16.to_le_bytes());
    v.extend_from_slice(&16u16.to_le_bytes());
    v.extend_from_slice(b"data");
    v.extend_from_slice(&data_len.to_le_bytes());
    for k in 0..b.len() {
        for x in [b.l[k], b.r[k]] {
            // TPDF dither, seeded: deterministic.
            let d = (rng.unit() - rng.unit()) / 32768.0;
            let s = ((x + d).clamp(-1.0, 1.0) * 32767.0).round() as i16;
            v.extend_from_slice(&s.to_le_bytes());
        }
    }
    fs::File::create(path)?.write_all(&v)?;
    Ok(v.len() as u64)
}

// ---------------------------------------------------------------- the sound set

/// One sound: dry design, reverb, loudness.
struct Sound {
    dry: St,
    space: Reverb,
    peak_db: f32,
}

/// Loudness rule (design/iz2/README.md, "Ses"): taps -24 dBFS (back -26), drag ticks -32,
/// navigation and refusal -18, saving -12 (deleting -14), important moments -3 to -6.
/// The app volume and the phone's media volume scale on top.
const TAP_DB: f32 = -24.0;
const TICK_DB: f32 = -32.0;
const NAV_DB: f32 = -18.0;
const SAVE_DB: f32 = -12.0;

/// Takımyıldız: glass and star dust in a bright, very long space.
fn constellation(name: &str, rng: &mut Rng) -> Sound {
    let bright = |rt60: f32, wet: f32| Reverb { rt60, damp: 0.55, size: 1.6, predelay: 0.03, wet, dry: 1.0 };
    let d = midi(74.0); // D5; scale D major pentatonic
    let pent = [0.0f32, 2.0, 4.0, 7.0, 9.0];
    match name {
        "tap" => {
            let mut b = St::new(0.5);
            bell(&mut b, 0.0, midi(93.0), 0.5, 0.001, 0.07, &GLASS, 0.0);
            Sound { dry: b, space: bright(3.5, 0.5), peak_db: TAP_DB }
        }
        "tick" => {
            let mut b = St::new(0.3);
            let n = 86.0 + pent[(rng.unit() * 5.0) as usize % 5];
            bell(&mut b, 0.0, midi(n), 0.4, 0.001, 0.03, &GLASS, rng.bi() * 0.5);
            Sound { dry: b, space: bright(2.5, 0.4), peak_db: TICK_DB }
        }
        "open" => {
            let mut b = St::new(0.8);
            bell(&mut b, 0.0, midi(86.0), 0.5, 0.001, 0.12, &GLASS, -0.3);
            bell(&mut b, 0.07, midi(93.0), 0.4, 0.001, 0.12, &GLASS, 0.3);
            Sound { dry: b, space: bright(4.0, 0.5), peak_db: NAV_DB }
        }
        "back" => {
            let mut b = St::new(0.4);
            sine(&mut b, 0.0, midi(93.0), midi(88.0), 0.05, 0.5, 0.002, 0.05, 0.0);
            Sound { dry: b, space: bright(3.0, 0.45), peak_db: TAP_DB - 2.0 }
        }
        "save" => {
            let mut b = St::new(1.2);
            bell(&mut b, 0.0, midi(86.0), 0.45, 0.002, 0.35, &GLASS, -0.2);
            bell(&mut b, 0.09, midi(93.0), 0.4, 0.002, 0.45, &GLASS, 0.2);
            sparkle(&mut b, rng, 0.1, 0.4, 8, 0.05, 4000.0, 8000.0);
            Sound { dry: b, space: bright(5.0, 0.6), peak_db: SAVE_DB }
        }
        "delete" => {
            let mut b = St::new(1.4);
            bell(&mut b, 0.0, midi(81.0), 0.45, 0.002, 0.3, &SOFT_BELL, 0.2);
            bell(&mut b, 0.12, midi(74.0), 0.45, 0.002, 0.45, &SOFT_BELL, -0.2);
            sine(&mut b, 0.12, d / 4.0, d / 4.0, 0.0, 0.25, 0.01, 0.25, 0.0);
            Sound { dry: b, space: bright(4.5, 0.5), peak_db: SAVE_DB - 2.0 }
        }
        "reject" => {
            let mut b = St::new(0.6);
            bell(&mut b, 0.0, midi(62.0), 0.5, 0.001, 0.05, &SOFT_BELL, 0.0);
            bell(&mut b, 0.09, midi(62.0), 0.45, 0.001, 0.05, &SOFT_BELL, 0.0);
            Sound { dry: b, space: bright(2.5, 0.35), peak_db: NAV_DB }
        }
        "done" => {
            let mut b = St::new(2.5);
            for (i, n) in pent.iter().enumerate() {
                bell(&mut b, i as f32 * 0.06, midi(86.0 + n), 0.35, 0.002, 0.6, &GLASS, -0.8 + i as f32 * 0.4);
            }
            sparkle(&mut b, rng, 0.2, 1.2, 26, 0.07, 3500.0, 9000.0);
            Sound { dry: b, space: bright(7.0, 0.7), peak_db: -6.0 }
        }
        "start" => {
            let mut b = St::new(3.0);
            for (i, n) in [0.0f32, 7.0, 14.0, 21.0].iter().enumerate() {
                let t = i as f32 * 0.12;
                bell(&mut b, t, d * 2f32.powf(n / 12.0), 0.45, 0.002, 0.9, &GLASS, -0.6 + i as f32 * 0.4);
                fm(&mut b, t, d * 2f32.powf(n / 12.0), 3.5, 1.2, 0.08, 0.002, 0.3, 0.0);
            }
            sparkle(&mut b, rng, 0.25, 1.6, 34, 0.08, 3000.0, 8500.0);
            Sound { dry: b, space: bright(7.5, 0.75), peak_db: -3.0 }
        }
        "end" => {
            let mut b = St::new(3.5);
            for (i, n) in [21.0f32, 14.0, 7.0, 0.0].iter().enumerate() {
                let t = i as f32 * 0.16;
                bell(&mut b, t, d * 2f32.powf(n / 12.0), 0.45, 0.002, 1.0, &GLASS, 0.6 - i as f32 * 0.4);
            }
            sine(&mut b, 0.5, d / 2.0, d / 2.0, 0.0, 0.35, 0.4, 1.6, 0.0);
            sparkle(&mut b, rng, 0.0, 0.8, 14, 0.06, 4000.0, 9000.0);
            Sound { dry: b, space: bright(8.0, 0.7), peak_db: -4.0 }
        }
        "mood" => {
            let mut b = St::new(4.0);
            for (i, n) in [0.0f32, 4.0, 7.0, 14.0, 19.0].iter().enumerate() {
                let f = d * 2f32.powf(n / 12.0);
                bell(&mut b, i as f32 * 0.025, f, 0.32, 0.09, 1.6, &SOFT_BELL, -0.8 + i as f32 * 0.4);
            }
            sparkle(&mut b, rng, 0.1, 2.2, 40, 0.06, 3500.0, 9000.0);
            Sound { dry: b, space: bright(8.0, 0.8), peak_db: -5.0 }
        }
        "notify" => {
            let mut b = St::new(2.0);
            bell(&mut b, 0.0, midi(81.0), 0.5, 0.002, 0.7, &GLASS, -0.3);
            bell(&mut b, 0.17, midi(88.0), 0.45, 0.002, 0.9, &GLASS, 0.3);
            Sound { dry: b, space: bright(6.0, 0.6), peak_db: -6.0 }
        }
        _ => unreachable!("{name}"),
    }
}

const NAMES: [&str; 12] = ["tap", "tick", "open", "back", "save", "delete", "reject", "done", "start", "end", "mood", "notify"];

fn main() {
    let out_root = std::env::args().nth(1).expect("usage: iz-sound <out_root>");
    let directions: [(&str, fn(&str, &mut Rng) -> Sound); 1] = [("constellation", constellation)];
    for (dir, make) in directions {
        let folder = Path::new(&out_root).join(dir).join("sounds");
        fs::create_dir_all(&folder).expect("create output folder");
        for name in NAMES {
            let mut rng = Rng::from_name(&format!("{dir}/{name}"));
            let s = make(name, &mut rng);
            let wet = reverb(&s.dry, &s.space);
            let done = finish(wet, s.peak_db);
            let path = folder.join(format!("{name}.wav"));
            let bytes = write_wav(&path, &done, &mut rng).expect("write wav");
            println!("{dir}/sounds/{name}.wav  {:.2} s  {bytes} bytes  peak {} dBFS", done.len() as f32 / SRF, s.peak_db);
        }
    }
}
