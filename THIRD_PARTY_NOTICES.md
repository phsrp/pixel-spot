# Third-party notices

## PixelPlayer

Parts of this app's interface are adapted from **PixelPlayer** (https://github.com/PixelPlayerHQ/PixelPlayer),
taken from commit `d51105d2ccc24220ce1e5c74e27ff5d20749b2ee` (11 May 2026). At that commit the project was released
under the MIT licence. PixelPlayer switched to a proprietary licence on 12 May 2026; nothing from after that
change is used here.

Adapted files live in `app/src/main/java/dev/vibe/pixelspot/pixelplay/` (package renamed, small changes to fit
Spotify). Layout ideas from PixelPlayer's full player, song list and queue are reused in `ui/FullPlayer.kt`,
`ui/Common.kt` and `ui/QueueSheet.kt`. Icons in `app/src/main/res/drawable/` (`rounded_*`, `round_*`, `ic_music_placeholder`) and the
font `app/src/main/res/font/gflex_variable.ttf` come from the same commit.

The full MIT licence text from that commit is in `licenses/PixelPlayer-LICENSE.txt`:

> Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated
> documentation files (the "Software"), to deal in the Software without restriction […]. The above copyright
> notice and this permission notice shall be included in all copies or substantial portions of the Software.

## Mystify

Friend activity (`app/src/main/java/dev/vibe/pixelspot/data/FriendsClient.kt`) is ported from **mystify-core**, part of
**Mystify** (https://github.com/Angelydapeely56/Mystify): its sign-in flow, feed address and feed format. Like
Mystify, it signs in with the id of Spotify's own desktop app. Mystify is under the MIT licence, and the full text is in `licenses/Mystify-LICENSE.txt`. None of its
playback, decryption or download code is used here.

The colours of the glass themes (`app/src/main/java/dev/vibe/pixelspot/ui/Glass.kt`) come from Mystify's theme files:
Aurora, Bubblegum, Daylight, Dusk, and its standard Liquid Glass look.
Their corner sizes do too.

The icons of the glass themes (`ui/MystifyIcons.kt`) come from **rust-glass**, the drawing library inside Mystify.
Copyright (c) 2026 Mohammad Amara, MIT licence (also available under Apache 2.0). Full text in `licenses/rust-glass-LICENSE.txt`.

The rule for "Forgotten favorites" on Home (`data/HomeFeed.kt`) also follows Mystify's.

## Backdrop

The glass themes' blur and bending use [Backdrop](https://github.com/Kyant0/AndroidLiquidGlass) by Kyant, under the
Apache License 2.0.

## Spotify App Remote SDK

`app/libs/spotify-app-remote-release-0.8.0.aar` is Spotify's official SDK, from
https://github.com/spotify/android-sdk/releases, under the Apache License 2.0
(`licenses/Spotify-Android-SDK-LICENSE.txt`). Use is subject to the Spotify Developer Terms.

## Spotify Web Playback SDK

Music inside the app is played by Spotify's official Web Playback SDK, loaded from Spotify when the app runs and not
included in this repository. Use is subject to the Spotify Developer Terms.

## Reorderable

Playlist dragging uses [Reorderable](https://github.com/Calvin-LL/Reorderable) by Calvin Liang, under the
Apache License 2.0.

## Google Sans Flex

`app/src/main/res/font/gflex_variable.ttf` is Google Sans Flex, under the SIL Open Font License 1.1
(`licenses/GoogleSansFlex-OFL.txt`).

## Theme colours

The app's themes use the published colour palettes of Rosé Pine, Gruvbox, Catppuccin, Nord, Atom One and
Tailwind CSS (Zinc).

## Trademarks

Spotify is a trademark of Spotify AB. Pixel Spot isn't made by, endorsed by or affiliated with Spotify.
