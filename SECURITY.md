# Security and privacy

Report security defects privately to the maintainer through an established private contact channel. Use GitHub private vulnerability reporting if it becomes available. Keep exploit details, keys, personal logs and media out of issues and pull requests.

Apertone Recorder requests camera and microphone access for capture. USB permission is granted per device. Media permissions support gallery access, including selected media on newer Android versions. Legacy storage permissions are version-limited. Foreground service and notification permissions support recording. The app manifest disables Android backup and does not request Internet access. Opening a project link hands it to another app.

Location is optional. A coordinate stamp is visible in the exported photo. Removing EXIF does not remove visible text. Check both before sharing. Review diagnostics locally, as they can include device, session and media details.

## Release review

The release manifest still declares the CamProbe, CapsDumpActivity and LutVerifyActivity diagnostic entry points as exported. Review their exposure and move development-only tooling to debug builds where appropriate before wider distribution. The present checks are not a penetration test.

The inherited release configuration uses the local historical Android debug signing identity. Treat it as a production secret. Keep it out of Git, CI, artifacts and logs. A maintainer verifies the public certificate on each release before upload. Preserve update continuity and document any future signing transition separately.
