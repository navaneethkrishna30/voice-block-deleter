<img src="src/main/resources/assets/voice-block-deleter/icon.png" width="128" align="right" alt="Logo: a grass block crumbling away under a speech bubble">

# Voice Block Deleter

Say a block's name out loud and it disappears around everyone. Try to beat Minecraft anyway.

A Fabric mod for Minecraft 26.3 and newer, made for playing with friends.

- Works with normal talking, also while you are on Discord. Speech is turned into text on your own computer. Only the matching word is sent to the server.
- Names hidden inside other words count: "enderman" contains "end", so end stone is gone. "Thousand" costs you your sand.
- Saying "ore" deletes every ore.
- Blocks you need to finish the game are safe: end portal frames, spawners and the dragon egg.
- English only.
- A second challenge, Voice Mob Spawner, spawns the mobs you say. See [below](#voice-mob-spawner).

## Install

Everyone needs the mod, and so does the server.

1. Install [Fabric](https://fabricmc.net/) and [Fabric API](https://modrinth.com/mod/fabric-api) for your Minecraft version (26.3 or newer).
2. Put `voice-block-deleter-<version>.jar` in the `mods` folder, on the server and on every player's computer.
3. Start the game. The first launch downloads the speech model once (about 660 MB).
4. It is off in a new world. An operator turns it on with `/blockdeleter start`.

While it is on, the top right of the screen shows it and which players it affects. Your microphone is only used while it affects you.

It runs on 64-bit Windows and Linux. The speech model uses about 1 GB of memory.

## Commands

On the server. All need operator rights, except `stats`. `/challenge start voice-block-deleter <players>` turns it on for some players only: then only their words count.

| Command | What it does |
|---|---|
| `/blockdeleter start` | Starts a new game and resets the stats |
| `/blockdeleter stop` | Ends the game and shows the ranking |
| `/blockdeleter pause`, `/blockdeleter resume` | Takes a break, keeps the stats |
| `/blockdeleter set-deletion-radius <0-64>` | Clears a circle around each player, in blocks. Default 16 |
| `/blockdeleter set-deletion-chunks <0-4>` | Clears whole chunks: 0 is your own chunk, 1 is 3x3, 4 is 9x9 |
| `/blockdeleter stats [player]` | Ranking, or one player's top words |
| `/blockdeleter say <text>` | Pretends someone said this |
| `/blockdeleter reload` | Loads the word list again |

The area always reaches from the top to the bottom of the world. The last area command wins.

On your own computer:

| Command | What it does |
|---|---|
| `/blockvoice` | Shows the microphone, its level and what was heard last |
| `/blockvoice mic [name]` | Picks a microphone |
| `/blockvoice mute`, `/blockvoice unmute` | Turns listening off and on |
| `/blockvoice showtext` | Shows everything it hears |

## Voice Mob Spawner

Say a mob's name and one spawns on every player. It uses the same microphone and speech model, and both challenges can run together. Then "enderman" also costs you your end stone.

- Names of five letters or more also count inside longer words. Short ones, such as cat or bee, only count as separate words.
- Blazes and endermen only spawn when a real one is within 64 blocks of the speaker, so you still have to find the first one.
- An extra Ender Dragon has only 5 hearts.
- At most 100 spoken mobs are alive at once.
- Hostile mobs don't exist on Peaceful.

| Command | What it does |
|---|---|
| `/mobspawner start`, `/mobspawner stop` | Turns it on for everyone, or off |
| `/challenge start voice-mob-spawner <players>` | Only the words of these players count |
| `/challenge set voice-mob-spawner <10-1000>` | How many spoken mobs can be alive |
| `/mobspawner clear` | Removes all spoken mobs |
| `/mobspawner say <text>` | Pretends someone said this |

## Word list

The server creates `config/voice-block-deleter.json` on its first start. A newer version of the mod only replaces it if you never edited it. Each group looks like this:

```json
{"say": ["tuff"], "soundsLike": ["tuf"], "alone": ["tough"], "blocks": ["*tuff*"]}
```

- `say`: block names. They also count inside longer words.
- `soundsLike`: mishearings. They only count as separate words.
- `alone`: everyday words. They only count when nothing else was said.
- `blocks`: block ids, where `*` matches anything.

A block that is in no group answers to its full name, such as "note block".

## Build

Needs Java 25.

```sh
./gradlew build                          # the mod, in build/libs
python3 tools/make_pack.py SERVER:PORT   # a Modrinth modpack that already lists your server
```

`tools/` also has `record.py` (record yourself saying the block names), `try.py` (say anything and see what it would delete) and `boost_test.py` (try different strengths for the word hints). They were written for Linux. The last two expect a Python environment and the speech model in `~/.cache/voice-block-deleter-test`.

## Roadmap

**Next:**

- `/blockvoice train`: shows each player one block name at a time and records it, with their agreement, so mishearings can be added and tested for every voice.
- Try [Cohere Transcribe 2.0 Nano](https://huggingface.co/CohereLabs/cohere-transcribe-2.0-nano) once a sherpa-onnx release supports it. Without any hints it already hears single block names better than Parakeet does.

**Later:** retraining the model on those recordings.

## Credits

- Idea and early code: [Speak No Blocks](https://modrinth.com/mod/speak-no-blocks) by yorunoken (MIT).
- Speech model: [Parakeet Unified EN 0.6B](https://huggingface.co/nvidia/parakeet-unified-en-0.6b) by NVIDIA ([NVIDIA Open Model License](https://www.nvidia.com/en-us/agreements/enterprise-software/nvidia-open-model-license/)), run with [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache-2.0).

## More challenges

This mod is part of [Panic's Challenges](https://github.com/navaneethkrishna30/panics-challenges), a modpack with all of them.

## License

[MIT](LICENSE.txt). You can freely use, copy, change and share this mod, also in your own mods, modpacks and videos. In return, credit it with a link to this repository: <https://github.com/navaneethkrishna30/voice-block-deleter>. The license text has that link, so keep the text with every copy.
