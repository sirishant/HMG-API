# Wireless Android Auto dropping about 2 minutes into a session

Found on the Hyundai Creta Electric India (`SU2IEV.IND`, 260430) in late November 2026; fixed in
`projection-extras` 1.1.13 (`AaBtcmAsync.java`, `BtcmQueue.java`). The cause is in stock GPM, so other
Gen5W cars may see it too (guess: not checked on another car).

**Proven** = seen in drive logs or at the interface level of the stock framework. **Guess** = not proven.

## Symptom

Wireless Android Auto froze for about 3.5 s and reconnected 5-11 s later, often at 2:01 into a session
or a multiple of it. The phone stayed on the car's Wi-Fi throughout (no disassociation logged): the head
unit closed the link.

## Mechanism (proven)

1. About every 2 minutes (2:01 after each session start, a stock phone behaviour, unchanged for weeks)
   the phone sends Android Auto's `BLUETOOTH_MESSAGE_PAIRING_REQUEST`.
2. Stock GPM handles it on its **GAL reader thread**, the thread that also reads the phone's ping
   replies, audio and video.
3. On the way it calls
   `com.broadcom.bt.hfdevice.hfbtcm.HfDeviceBTCMManager.IbtcmSetupConnectivityConnectionStatus(int, boolean, int)`,
   a void framework method whose binder call into the car's Bluetooth connection manager (BTCM) is
   synchronous: the reader thread waits for BTCM's answer.
4. BTCM normally answers in about 0.05 s. While it is paging absent paired phones it can take 5-12 s.
5. Blocked, the reader thread can't read the phone's ping reply, so GPM's 3000 ms ping timer (on its
   idle main thread) fires: "AA ping timed out". The session ends.

Evidence: the reader thread's next line after the call is always its "Reading Loop - end", at the moment
the call returns; GPM's own "a second has passed since the pairing request" message (posted only after
the call returns) came exactly 1.0 s later every time. The `false` call at session end blocked GPM's
main thread the same way (up to 8.6 s), because BTCM serialises the two.

Nothing the call returns is used: right after it, GPM schedules a fixed "delayed pairing" reply for 1 s
later, and BTCM's real answer comes later through its own broadcast.

## How often (proven, from the drive logs)

| Period | Driving with AA | Drops with the car on | Of which this mechanism |
|---|---|---|---|
| 15-25 Nov | about 11.8 h | 3 (about 0.25 an hour) | 1 (the reader thread blocked 6.8 s) |
| 26 Nov | about 29 min (plus 38 min parked) | 4 (about 6 an hour driving) | all 4 (blocked 5.7-12.5 s) |

- Pairing requests that reached BTCM, 15-25 Nov: 43, median wait about 0.06 s; two over 3 s.
- 26 Nov: 10 requests, 4 blocked 5.7-12.5 s (every one a drop), 1 blocked 0.94 s (survived).
- BTCM's paging cycle (one auto-connect attempt per absent paired phone) ran at a steady 5.1-6.0 s in
  about 12 hours of earlier driving. In the windows with drops it stretched to 7-12 s, at times 23 s.
  **Why BTCM was slower on that day is not proven**; the log tag that would show it (`BTCMService`) was
  not being logged then. CPU starvation is ruled out (GPM's other timers kept time).

Ruled out as triggers (proven from threads and timings): cluster turn-by-turn traffic, the EV logger,
our Bluetooth watchdog rules, Wi-Fi/hostapd, a GPM crash or main-thread stall.

## Fix (projection-extras 1.1.13)

In the GPM process only, the BTCM call is hooked by name and posted to one first-in-first-out worker
thread; GPM's thread returns at once. Order is kept (a `true` is always sent before the `false` that
follows it), the original runs on the worker, and a call that can't be posted runs in place, as stock.
Calls of 1 s or more are logged:

    Android Auto: the car's Bluetooth manager took N ms for the connectivity status (connected=true, reason 0), off GPM's reader thread

Always on, no setting. Host test: `BtcmQueueTest` (15 checks, including a must-fail control on the
synchronous stock behaviour).

## Result on the car (proven, as far as the logs go)

- In later drives BTCM waits of 13-29 s were logged at the 2-minute pairing requests, and Android Auto
  stayed connected through them.
- The first full drive with 1.1.13 had no drop while driving.
- Android Auto still ends with a ping timeout at other moments (for example at car-off, and once during
  a large package install). Those are not this mechanism and are not analysed here.
- Guess, still to watch: the phone accepts BTCM's state being set a few seconds late. Before the fix it
  was set just as late, but by then the session was already gone.

## Without the fix

Deleting paired phones that are no longer used from the car's Bluetooth list shortens BTCM's paging
cycle, which is what the blocked call waits on. It can be undone by pairing again.

## Not covered

Other synchronous Bluetooth calls on the same path return values GPM uses (call status, the connected
hands-free device) and answered in 0-10 ms in every logged request, so they were left alone.
