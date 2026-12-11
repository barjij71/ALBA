# ALBA Termux integration

ALBA can submit an explicitly approved shell command to Termux through the
official `com.termux.RUN_COMMAND` service. Commands run in Termux background
mode; Termux does not need to open its terminal activity for ordinary runs.
ALBA receives stdout, stderr and the exit code through a one-shot PendingIntent.

## Requirements

- Install the official Termux app from a supported source.
- Use Termux version 0.109 or newer to return command results to ALBA.
- Open Termux once and complete its first-run bootstrap.
- In Termux, set `allow-external-apps=true` in
  `~/.termux/termux.properties`, then restart Termux.
- In Android Settings, grant ALBA the additional permission
  **Run commands in Termux environment**.

The external-app setting is a broad Termux trust switch. Only enable it when
you trust ALBA and every other app to which you grant the RUN_COMMAND
permission. Do not grant that permission to untrusted applications.

## Use

In ALBA, issue an explicit request such as:

```text
نفذ في تيرمكس: pwd && ls -la
```

Every terminal command is classified as SENSITIVE and must pass ALBA's
approval card. Terminal commands are explicitly excluded from standing
auto-approval rules. The command is bounded by a 90-second shell timeout.
ALBA records the returned exit status and caps displayed stdout/stderr to
protect the conversation from oversized output.

## Current limitations

- Commands run in Termux's user environment, not Android root.
- Android may block service starts when ALBA is background-restricted.
- A timed-out shell command is stopped by the Termux timeout wrapper; detached
  child processes created by a command may outlive the wrapper.
- Cancelling the task in ALBA currently stops waiting for the result but does
  not guarantee immediate termination of the running Termux process. The
  command remains bounded by the 90-second shell timeout; process-level
  cancellation is not implemented yet.
- The bridge is not considered device-verified until it has been exercised on
  a phone with the actual Termux version, permission and property configured.
