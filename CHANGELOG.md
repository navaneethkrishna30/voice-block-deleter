# Changelog

## 1.6.0

- Mob Names is now called Voice Mob Spawner. Start it with `/mobspawner start` or `/challenge start voice-mob-spawner`.
- Knows more mishearings of mob names.
- Server and players both need this version.

## 1.5.0

- New challenge Mob Names: say a mob's name and it spawns on everyone. Start it with `/mobnames start`.
- Hears very short words better, for block names too: when nothing comes out, it listens to the same recording again in other ways.
- A word that the speech model repeats counts once.
- Server and players both need this version for Mob Names.

## 1.4.0

- Off in a new world until an operator starts it. The state is now saved with the world.
- Shows at the top right that it is on, and for whom.
- Can affect some players only, with `/challenge`.
- The microphone is only used while the challenge affects you.
- Server and players both need this version.

## 1.3.1

- Hears short words better, and knows more mishearings.

## 1.3.0

- Hears block names better: a newer speech model, which now knows which block names to expect.
- More known mishearings in the word list. A list you never edited is updated by itself.
- The new model is downloaded once (about 660 MB). You can delete the old folder `voice-block-deleter/parakeet-tdt-0.6b-v2-int8`.

## 1.2.1

- Works on Minecraft 26.3, 26.4 and 26.4.1 with one file. Minecraft 1.21.11 stays on 1.2.0.

## 1.2.0

- New name: Voice Block Deleter, which used to be Say It Gone. It also has a logo now.
- Commands are now `/blockdeleter` (server) and `/blockvoice` (your own microphone).
- Everyone has to update, and the old mod has to be removed.
- To keep your settings, rename `config/say-it-gone.json` and `config/say-it-gone-session.json` on the server to `voice-block-deleter.json` and `voice-block-deleter-session.json`. Players can rename the `say-it-gone` folder to `voice-block-deleter` to skip the model download.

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
