//! Pure multi-timer engine.
//!
//! The engine owns no clock and no OS handle: every operation takes
//! `now_elapsed_ms` (monotonic, e.g. Android `SystemClock.elapsedRealtime()`)
//! and `now_wall_ms` (epoch ms) from the caller. That makes all timing
//! behaviour deterministic and host-testable.
//!
//! Deadline model: a running timer stores an *anchor* pair
//! `(anchor_elapsed_ms, anchor_remaining_ms)` plus a persisted
//! `ends_wall_ms`. Remaining time while running is derived from the
//! monotonic anchor (immune to wall-clock changes in the same boot);
//! `ends_wall_ms` is what survives reboot/process death and is used to
//! rebase the anchor on restore.

use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

/// `repeat_total == 0` means repeat forever.
pub const INFINITE_REPEATS: i64 = 0;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct TimerSpec {
    pub id: String,
    pub name: String,
    pub duration_ms: i64,
    /// ARGB colour as a signed 64-bit int (Kotlin `Color.toArgb().toLong()` style).
    pub color_argb: i64,
    /// `>= 1` finite total cycles, `0` = infinite.
    pub repeat_total: i64,
    pub sound_uri: Option<String>,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum TimerStatus {
    Running,
    Paused,
    Finished,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct TimerState {
    pub id: String,
    pub name: String,
    pub duration_ms: i64,
    pub remaining_ms: i64,
    pub status: TimerStatus,
    pub repeats_done: i64,
    pub repeat_total: i64,
    pub color_argb: i64,
    pub sound_uri: Option<String>,
    /// Wall-clock deadline (epoch ms); `0` when paused/finished.
    pub ends_wall_ms: i64,
    /// `remaining / duration`, clamped to `0.0..=1.0`.
    pub progress: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct TickEvent {
    pub id: String,
    /// A cycle ended. For finite timers this may also be the final cycle.
    pub cycle_finished: bool,
    /// No more cycles will run; the timer is now `Finished`.
    pub final_finished: bool,
    pub state: TimerState,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
struct Internal {
    spec: TimerSpec,
    status: TimerStatus,
    anchor_elapsed_ms: i64,
    anchor_remaining_ms: i64,
    ends_wall_ms: i64,
    repeats_done: i64,
    seq: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
struct Export {
    timers: Vec<Internal>,
    next_seq: u64,
}

#[derive(Default)]
pub struct Engine {
    timers: BTreeMap<String, Internal>,
    next_seq: u64,
}

impl Engine {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn create(
        &mut self,
        spec: TimerSpec,
        now_elapsed_ms: i64,
        now_wall_ms: i64,
    ) -> Result<TimerState, String> {
        if spec.id.trim().is_empty() {
            return Err("id must not be empty".into());
        }
        if spec.duration_ms < 1_000 {
            return Err("duration_ms must be >= 1000".into());
        }
        if spec.repeat_total < 0 {
            return Err("repeat_total must be >= 0".into());
        }
        if self.timers.contains_key(&spec.id) {
            return Err(format!("duplicate timer id: {}", spec.id));
        }
        let seq = self.next_seq;
        self.next_seq += 1;
        let internal = Internal {
            ends_wall_ms: now_wall_ms + spec.duration_ms,
            spec,
            status: TimerStatus::Running,
            anchor_elapsed_ms: now_elapsed_ms,
            anchor_remaining_ms: 0, // filled below from spec duration
            repeats_done: 0,
            seq,
        };
        let mut internal = internal;
        internal.anchor_remaining_ms = internal.spec.duration_ms;
        let snapshot = snapshot_of(&internal, now_elapsed_ms);
        self.timers.insert(internal.spec.id.clone(), internal);
        Ok(snapshot)
    }

    pub fn pause(
        &mut self,
        id: &str,
        now_elapsed_ms: i64,
    ) -> Result<TimerState, String> {
        let t = self.get_mut(id)?;
        if t.status == TimerStatus::Running {
            t.anchor_remaining_ms = remaining_at(t, now_elapsed_ms);
            t.anchor_elapsed_ms = now_elapsed_ms;
            t.ends_wall_ms = 0;
            t.status = TimerStatus::Paused;
        }
        Ok(snapshot_of(t, now_elapsed_ms))
    }

    pub fn resume(
        &mut self,
        id: &str,
        now_elapsed_ms: i64,
        now_wall_ms: i64,
    ) -> Result<TimerState, String> {
        let t = self.get_mut(id)?;
        if t.status == TimerStatus::Paused {
            t.anchor_elapsed_ms = now_elapsed_ms;
            t.ends_wall_ms = now_wall_ms + t.anchor_remaining_ms;
            t.status = TimerStatus::Running;
        }
        Ok(snapshot_of(t, now_elapsed_ms))
    }

    /// Reset from any status: full duration again, repeat counter cleared,
    /// timer running with a fresh wall-clock deadline. Id is preserved, so
    /// alarms/notifications keyed by id stay attached to this timer.
    pub fn reset(
        &mut self,
        id: &str,
        now_elapsed_ms: i64,
        now_wall_ms: i64,
    ) -> Result<TimerState, String> {
        let t = self.get_mut(id)?;
        t.anchor_elapsed_ms = now_elapsed_ms;
        t.anchor_remaining_ms = t.spec.duration_ms;
        t.ends_wall_ms = now_wall_ms + t.spec.duration_ms;
        t.repeats_done = 0;
        t.status = TimerStatus::Running;
        Ok(snapshot_of(t, now_elapsed_ms))
    }

    pub fn add_time(
        &mut self,
        id: &str,
        delta_ms: i64,
        now_elapsed_ms: i64,
        now_wall_ms: i64,
    ) -> Result<TimerState, String> {
        // Check existence first so the borrow below stays simple.
        if !self.timers.contains_key(id) {
            return Err(format!("unknown timer id: {id}"));
        }
        let status = self.timers[id].status;
        if status == TimerStatus::Finished {
            return Ok(self.snapshot(id, now_elapsed_ms).unwrap());
        }
        let new_remaining = {
            let t = &self.timers[id];
            remaining_at(t, now_elapsed_ms) + delta_ms
        };
        if new_remaining <= 0 {
            let _ = self.expire_one(id, now_elapsed_ms, now_wall_ms);
            return Ok(self.snapshot(id, now_elapsed_ms).unwrap());
        }
        let t = self.timers.get_mut(id).unwrap();
        t.anchor_elapsed_ms = now_elapsed_ms;
        t.anchor_remaining_ms = new_remaining;
        if t.status == TimerStatus::Running {
            t.ends_wall_ms = now_wall_ms + new_remaining;
        }
        Ok(snapshot_of(t, now_elapsed_ms))
    }

    pub fn dismiss(&mut self, id: &str) -> bool {
        self.timers.remove(id).is_some()
    }

    /// Advance all running timers to `now`; return one event per cycle
    /// that ended. Cycles missed while the device slept restart from
    /// `now` with a full duration (no silent catch-up skipping).
    pub fn tick(&mut self, now_elapsed_ms: i64, now_wall_ms: i64) -> Vec<TickEvent> {
        let due: Vec<String> = self
            .timers
            .values()
            .filter(|t| {
                t.status == TimerStatus::Running
                    && remaining_at(t, now_elapsed_ms) <= 0
            })
            .map(|t| t.spec.id.clone())
            .collect();
        let mut events: Vec<(u64, TickEvent)> = Vec::new();
        for id in due {
            if let Some(ev) = self.expire_one(&id, now_elapsed_ms, now_wall_ms) {
                let seq = self.timers[&id].seq;
                events.push((seq, ev));
            }
        }
        events.sort_by_key(|(seq, _)| *seq);
        events.into_iter().map(|(_, ev)| ev).collect()
    }

    pub fn snapshot(&self, id: &str, now_elapsed_ms: i64) -> Option<TimerState> {
        self.timers.get(id).map(|t| snapshot_of(t, now_elapsed_ms))
    }

    /// All timers in creation order.
    pub fn all(&self, now_elapsed_ms: i64) -> Vec<TimerState> {
        let mut timers: Vec<&Internal> = self.timers.values().collect();
        timers.sort_by_key(|t| t.seq);
        timers
            .into_iter()
            .map(|t| snapshot_of(t, now_elapsed_ms))
            .collect()
    }

    pub fn export_state(&self) -> String {
        let mut timers: Vec<Internal> = self.timers.values().cloned().collect();
        timers.sort_by_key(|t| t.seq);
        serde_json::to_string(&Export {
            timers,
            next_seq: self.next_seq,
        })
        .unwrap_or_else(|_| "{\"timers\":[],\"next_seq\":0}".into())
    }

    /// Replace all state from [`Engine::export_state`]. Running timers are
    /// rebased: remaining time comes from the persisted wall-clock deadline
    /// (monotonic anchors are meaningless across reboot). A timer whose
    /// deadline passed while off stays `Running` with 0 remaining, so the
    /// next `tick` emits its expiry event exactly once.
    pub fn import_state(
        &mut self,
        json: &str,
        now_elapsed_ms: i64,
        now_wall_ms: i64,
    ) -> Result<(), String> {
        let export: Export =
            serde_json::from_str(json).map_err(|e| format!("invalid saved state: {e}"))?;
        self.timers.clear();
        self.next_seq = export.next_seq;
        for mut t in export.timers {
            if t.status == TimerStatus::Running {
                let remaining_wall = t.ends_wall_ms - now_wall_ms;
                t.anchor_elapsed_ms = now_elapsed_ms;
                t.anchor_remaining_ms = remaining_wall.max(0);
            }
            self.timers.insert(t.spec.id.clone(), t);
        }
        Ok(())
    }

    fn get_mut(&mut self, id: &str) -> Result<&mut Internal, String> {
        self.timers
            .get_mut(id)
            .ok_or_else(|| format!("unknown timer id: {id}"))
    }

    fn expire_one(
        &mut self,
        id: &str,
        now_elapsed_ms: i64,
        now_wall_ms: i64,
    ) -> Option<TickEvent> {
        let t = self.timers.get_mut(id)?;
        if t.status != TimerStatus::Running {
            return None;
        }
        t.repeats_done += 1;
        let is_final = t.spec.repeat_total != INFINITE_REPEATS
            && t.repeats_done >= t.spec.repeat_total;
        if is_final {
            t.status = TimerStatus::Finished;
            t.anchor_elapsed_ms = now_elapsed_ms;
            t.anchor_remaining_ms = 0;
            t.ends_wall_ms = 0;
        } else {
            t.anchor_elapsed_ms = now_elapsed_ms;
            t.anchor_remaining_ms = t.spec.duration_ms;
            t.ends_wall_ms = now_wall_ms + t.spec.duration_ms;
        }
        Some(TickEvent {
            id: id.to_string(),
            cycle_finished: true,
            final_finished: is_final,
            state: snapshot_of(t, now_elapsed_ms),
        })
    }
}

fn remaining_at(t: &Internal, now_elapsed_ms: i64) -> i64 {
    match t.status {
        TimerStatus::Running => {
            (t.anchor_remaining_ms - (now_elapsed_ms - t.anchor_elapsed_ms)).max(0)
        }
        TimerStatus::Paused => t.anchor_remaining_ms.max(0),
        TimerStatus::Finished => 0,
    }
}

fn snapshot_of(t: &Internal, now_elapsed_ms: i64) -> TimerState {
    let remaining_ms = remaining_at(t, now_elapsed_ms);
    let progress = if t.spec.duration_ms > 0 {
        (remaining_ms as f64 / t.spec.duration_ms as f64).clamp(0.0, 1.0)
    } else {
        0.0
    };
    TimerState {
        id: t.spec.id.clone(),
        name: t.spec.name.clone(),
        duration_ms: t.spec.duration_ms,
        remaining_ms,
        status: t.status,
        repeats_done: t.repeats_done,
        repeat_total: t.spec.repeat_total,
        color_argb: t.spec.color_argb,
        sound_uri: t.spec.sound_uri.clone(),
        ends_wall_ms: if t.status == TimerStatus::Running {
            t.ends_wall_ms
        } else {
            0
        },
        progress,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn spec(id: &str, duration_ms: i64, repeat_total: i64) -> TimerSpec {
        TimerSpec {
            id: id.into(),
            name: id.into(),
            duration_ms,
            color_argb: 0,
            repeat_total,
            sound_uri: None,
        }
    }

    #[test]
    fn remaining_counts_down_and_finishes_once() {
        let mut e = Engine::new();
        e.create(spec("a", 60_000, 1), 1_000, 10_000).unwrap();
        let s = e.snapshot("a", 31_000).unwrap();
        assert_eq!(s.remaining_ms, 30_000);
        assert!(e.tick(31_000, 40_000).is_empty());
        let evs = e.tick(61_000, 70_000);
        assert_eq!(evs.len(), 1);
        assert!(evs[0].final_finished);
        assert_eq!(e.snapshot("a", 62_000).unwrap().status, TimerStatus::Finished);
        // No second event on later ticks.
        assert!(e.tick(120_000, 130_000).is_empty());
    }

    #[test]
    fn pause_freezes_and_resume_shifts() {
        let mut e = Engine::new();
        e.create(spec("a", 60_000, 1), 0, 0).unwrap();
        e.pause("a", 10_000).unwrap();
        assert_eq!(e.snapshot("a", 999_000).unwrap().remaining_ms, 50_000);
        e.resume("a", 999_000, 5_000_000).unwrap();
        assert_eq!(e.snapshot("a", 1_004_000).unwrap().remaining_ms, 45_000);
        assert_eq!(e.snapshot("a", 1_004_000).unwrap().ends_wall_ms, 5_050_000);
    }

    #[test]
    fn finite_repeats_then_final() {
        let mut e = Engine::new();
        e.create(spec("a", 10_000, 3), 0, 0).unwrap();
        let e1 = e.tick(10_000, 10_000);
        assert_eq!(e1.len(), 1);
        assert!(e1[0].cycle_finished && !e1[0].final_finished);
        assert_eq!(e1[0].state.remaining_ms, 10_000);
        let e2 = e.tick(20_000, 20_000);
        assert!(e2[0].cycle_finished && !e2[0].final_finished);
        let e3 = e.tick(30_000, 30_000);
        assert!(e3[0].final_finished);
        assert_eq!(e3[0].state.repeats_done, 3);
    }

    #[test]
    fn infinite_repeats_never_finish() {
        let mut e = Engine::new();
        e.create(spec("a", 5_000, INFINITE_REPEATS), 0, 0).unwrap();
        for i in 1..=10 {
            let evs = e.tick(i * 5_000, i * 5_000);
            assert_eq!(evs.len(), 1);
            assert!(!evs[0].final_finished);
        }
        assert_eq!(e.snapshot("a", 50_000).unwrap().status, TimerStatus::Running);
    }

    #[test]
    fn add_time_extends_and_can_expire() {
        let mut e = Engine::new();
        e.create(spec("a", 60_000, 1), 0, 0).unwrap();
        e.add_time("a", 30_000, 10_000, 10_000).unwrap();
        assert_eq!(e.snapshot("a", 10_000).unwrap().remaining_ms, 80_000);
        e.add_time("a", -80_000, 10_000, 10_000).unwrap();
        assert_eq!(e.snapshot("a", 10_000).unwrap().status, TimerStatus::Finished);
    }

    #[test]
    fn export_import_rebases_after_reboot() {
        let mut e = Engine::new();
        e.create(spec("a", 60_000, 1), 5_000, 100_000).unwrap();
        let saved = e.export_state();
        // Reboot: monotonic clock back near 0, wall clock 20s later.
        let mut e2 = Engine::new();
        e2.import_state(&saved, 2_000, 130_000).unwrap();
        assert_eq!(e2.snapshot("a", 2_000).unwrap().remaining_ms, 30_000);
        assert_eq!(e2.snapshot("a", 17_000).unwrap().remaining_ms, 15_000);
    }

    #[test]
    fn import_past_deadline_expires_on_first_tick() {
        let mut e = Engine::new();
        e.create(spec("a", 60_000, 1), 0, 100_000).unwrap();
        let saved = e.export_state();
        let mut e2 = Engine::new();
        e2.import_state(&saved, 0, 500_000).unwrap();
        let evs = e2.tick(0, 500_000);
        assert_eq!(evs.len(), 1);
        assert!(evs[0].final_finished);
    }

    #[test]
    fn validation_and_missing_ids() {
        let mut e = Engine::new();
        assert!(e.create(spec("a", 500, 1), 0, 0).is_err());
        e.create(spec("a", 60_000, 1), 0, 0).unwrap();
        assert!(e.create(spec("a", 60_000, 1), 0, 0).is_err());
        assert!(e.pause("nope", 0).is_err());
        assert!(e.dismiss("a"));
        assert!(!e.dismiss("a"));
        assert!(e.snapshot("a", 0).is_none());
    }

    #[test]
    fn multiple_timers_expire_independently() {
        let mut e = Engine::new();
        e.create(spec("short", 10_000, 1), 0, 0).unwrap();
        e.create(spec("long", 60_000, 1), 0, 0).unwrap();
        let evs = e.tick(10_000, 10_000);
        assert_eq!(evs.len(), 1);
        assert_eq!(evs[0].id, "short");
        assert_eq!(e.snapshot("long", 10_000).unwrap().remaining_ms, 50_000);
        assert_eq!(e.all(10_000).len(), 2);
    }

    #[test]
    fn reset_running_restores_full_and_clears_repeats() {
        let mut e = Engine::new();
        e.create(spec("a", 10_000, 3), 0, 0).unwrap();
        let evs = e.tick(10_000, 10_000); // cycle 1 done, next cycle started
        assert_eq!(evs[0].state.repeats_done, 1);
        let s = e.reset("a", 15_000, 15_000).unwrap();
        assert_eq!(s.status, TimerStatus::Running);
        assert_eq!(s.remaining_ms, 10_000);
        assert_eq!(s.repeats_done, 0);
        assert_eq!(s.ends_wall_ms, 25_000);
        // Full set of cycles runs again before final finish.
        assert!(!e.tick(25_000, 25_000)[0].final_finished);
        assert!(!e.tick(35_000, 35_000)[0].final_finished);
        assert!(e.tick(45_000, 45_000)[0].final_finished);
    }

    #[test]
    fn reset_paused_starts_running_at_full_duration() {
        let mut e = Engine::new();
        e.create(spec("a", 60_000, 1), 0, 0).unwrap();
        e.pause("a", 10_000).unwrap();
        let s = e.reset("a", 999_000, 5_000_000).unwrap();
        assert_eq!(s.status, TimerStatus::Running);
        assert_eq!(s.remaining_ms, 60_000);
        assert_eq!(s.ends_wall_ms, 5_060_000);
    }

    #[test]
    fn reset_finished_runs_again() {
        let mut e = Engine::new();
        e.create(spec("a", 5_000, 1), 0, 0).unwrap();
        assert!(e.tick(5_000, 5_000)[0].final_finished);
        let s = e.reset("a", 9_000, 100_000).unwrap();
        assert_eq!(s.status, TimerStatus::Running);
        assert_eq!(s.remaining_ms, 5_000);
        assert!(e.tick(14_000, 109_000)[0].final_finished);
    }

    #[test]
    fn reset_unknown_id_errors() {
        let mut e = Engine::new();
        assert!(e.reset("nope", 0, 0).is_err());
    }
}

