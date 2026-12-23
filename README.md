<img src="src/main/resources/assets/voice-block-deleter/icon.png" width="128" align="right" alt="Logo: a grass block crumbling away under a speech bubble">

# Voice Block Deleter

Say a block's name out loud and it disappears around everyone. Try to beat Minecraft anyway.

A Fabric mod for Minecraft 1.21.11, made for playing with friends.

- Works with normal talking, also while you are on Discord. Speech is turned into text on your own computer. Only the matching word is sent to the server.
- Names hidden inside other words count: "enderman" contains "end", so end stone is gone. "Thousand" costs you your sand.
- Saying "ore" deletes every ore.
- Blocks you need to finish the game are safe: end portal frames, spawners and the dragon egg.
- English only.

## Install

Everyone needs the mod, and so does the server.

1. Install [Fabric](https://fabricmc.net/) and [Fabric API](https://modrinth.com/mod/fabric-api) for 1.21.11.
2. Put `voice-block-deleter-<version>.jar` in the `mods` folder, on the server and on every player's computer.
3. Start the game. The first launch downloads the speech model once (about 660 MB).

It runs on 64-bit Windows and Linux (Windows is not tested yet). The speech model uses about 1 GB of memory.

## Commands

On the server. All need operator rights, except `stats`.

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

## Word list

The server creates `config/voice-block-deleter.json` on its first start. A newer version of the mod does not change an existing file. Each group looks like this:

```json
{"say": ["tuff"], "soundsLike": ["tuf"], "alone": ["tough"], "blocks": ["*tuff*"]}
```

- `say`: block names. They also count inside longer words.
- `soundsLike`: mishearings. They only count as separate words.
- `alone`: everyday words. They only count when nothing else was said.
- `blocks`: block ids, where `*` matches anything.

A block that is in no group answers to its full name, such as "note block".

## Build

Needs Java 21.

```sh
./gradlew build                          # the mod, in build/libs
python3 tools/make_pack.py SERVER:PORT   # a Modrinth modpack that already lists your server
```

`tools/` also has `record.py` (record yourself saying the block names), `try.py` (say anything and see what it would delete) and `boost_test.py` (see the roadmap). They were written for Linux. The last two expect a Python environment and the speech model in `~/.cache/voice-block-deleter-test`.

## Roadmap

**1.3: better hearing**

- Tell the speech engine which words to expect. Measured with `tools/boost_test.py` on 143 recorded block names: a boost of 1.5 raised the right deletions from 120 to 128, with none from noise or normal sentences. A boost of 3 is too much: it hears blocks in plain noise.
- `/blockvoice train`: shows each player one block name at a time and records it, with their agreement, so mishearings can be added and tested for every voice.

**Later:** retraining the model on those recordings.

## Credits

- Idea and early code: [Speak No Blocks](https://modrinth.com/mod/speak-no-blocks) by yorunoken (MIT).
- Speech model: [Parakeet TDT 0.6B v2](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v2) by NVIDIA (CC-BY-4.0), run with [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache-2.0).

MIT license, see [LICENSE.txt](LICENSE.txt).
