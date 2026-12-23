# Changelog

## 1.1.1

- Chat shows every recognized word: `Player said "enderman", deleting the block end stone`, also when none are nearby.
- Only the server needs this version. It works with 1.1.0 players.

## 1.1.0

- New speech engine (Parakeet instead of Whisper), which hears block names much better. The model download is now 660 MB and continues where it stopped.
- Words for many more blocks. Every other breakable block answers to its full name.
- Water and lava flow back in after they are deleted.
- New commands: `start`, `stop`, `stats`, `set-deletion-radius` and `set-deletion-chunks`.
- Works in noisy rooms, where phrases used to run into each other.
- Players on 1.0.0 have to update.

## 1.0.0

- First version, with Whisper for speech.
