# Contributing

Thanks for helping out! You can write issues and pull requests in English or German.

## Found a bug or have an idea?

[Open an issue](https://github.com/NotTheCray/phone_mirror/issues/new/choose). Please look first whether there already is one. Report security problems as described in [SECURITY.md](SECURITY.md).

## Changing the code

For larger changes, open an issue first, so you do not put work into something that does not fit. For small fixes, send a pull request right away.

1. Fork the repository and create a branch.
2. Set up your tools as described under [Build it yourself](README.md#build-it-yourself).
3. Make your change. Add a test if the behavior changes.
4. Run the tests:

   ```bash
   cd pc && npm ci && npm run build && npm test
   cd pc/src-tauri && cargo test
   cd android && ./gradlew testDebugUnitTest
   ```

5. Open a pull request against `main`. GitHub runs the same tests again.

Keep a pull request to one topic. Commit messages start with a type, for example `fix(pc): keep the window on top after a reconnect`.

## Trying the PC app without a phone

`pc/tools/fakephone.mjs` pretends to be a phone and plays a beep. Start Phone Mirror on the PC, then run this and accept the new phone:

```bash
node pc/tools/fakephone.mjs 30000
```

## The network protocol

Both apps have to speak the same protocol. If you change it, change `protocol/PROTOCOL.md`, the PC app and the Android app in the same pull request.

## License

Your contribution is published under the [GPL-3.0](LICENSE), like the rest of the project.
