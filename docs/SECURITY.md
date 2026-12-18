# How Orbit protects your data

Orbit encrypts saved provider credentials and desktop pairing records with keys held by Android Keystore.
Connection diagnostics hide known credential values before they reach the error log.

## Pairing with Orbit Desktop

Check the fingerprint on the PC before confirming the phone. The code is short-lived and bound to the
desktop identity and the addresses it advertised. Orbit uses an authenticated, encrypted Noise session.
A disconnected session does not replay a request.

Only tasks in folders shared by the desktop are available for task review. On the phone, a command
or file change needs a complete, unchanged preview. Risky commands require a second confirmation.
Fleet guidance and replies do not approve actions. You can revoke a phone from the PC.

## PC file sharing (Orbit PC Companion)

Use a current version of Orbit PC Companion. Both USB and Wi-Fi pairing verify that the PC knows
the code without sending the code itself. Subsequent requests use authenticated encryption.
