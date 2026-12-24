# Öffi NG for Pebble

A watch app for [Öffi NG](../README.md): public transport departures and trip navigation on your Pebble.

Öffi NG on your Android phone does all the work and sends the results to the watch through PebbleKit Android. The watch app needs no internet access of its own; a small script in the Pebble phone app (`src/pkjs/index.js`) gives it the location of the phone.

<p>
  <img src="screenshots/menu.png" alt="Main menu" width="200">
  <img src="screenshots/navigation.png" alt="Navigation" width="200">
  <img src="screenshots/nearby.png" alt="Departures nearby" width="200">
</p>
<p>
  <img src="screenshots/favorites.png" alt="Favorite stations" width="200">
  <img src="screenshots/timeline.png" alt="Trip legs in the timeline" width="200">
  <img src="screenshots/pin.png" alt="Timeline pin of a leg" width="200">
</p>

## Features

* **Navigation** follows the trip Öffi NG is navigating, with a live countdown to the next event, the line, platform and transfer, and vibrations for reminders and alarms. Öffi NG opens the watch app on alerts. Select opens a menu to see the whole trip, refresh or end the navigation.
* **Navigate to** asks for a destination by voice, lets you pick the matching stop or place, and starts navigation from where you are, or from a station if chosen on its departures. Only on watches with a microphone.
* **Nearby** lists the stations around you with their distance and departures.
* **Favorites** lists your favorite stations and their departures.
* **Departures** open the next stops of the line; selecting a stop twice navigates there with this departure. A long press on select refreshes the departures.
* **Timeline** pins for every leg of a navigated trip and for the arrival.

Runs on basalt, chalk, diorite, emery, flint and gabbro. On the Watchy, which runs the flint build, the app uses the full 200x200 display (see `src/c/watchy.c`).

## Requirements

Öffi NG with Pebble support on your phone, and a Pebble phone app that supports PebbleKit Android 2.

## Building

Install [pebble-tool](https://github.com/coredevices/pebble-tool) with the SDK, and [just](https://github.com/casey/just). Then, in this folder:

```sh
just build                        # build/pebble.pbw for every platform
just install-emulator basalt      # run it in an emulator
just install-phone 192.168.1.23   # install on your watch through the phone's developer connection
```

`just` lists every recipe.

## Translations

Texts are wrapped in `_("…")` in the C sources, with English as the source language. Translations live in `po/<language>.po` and are compiled into the app on every build.

After changing texts, run `just po` (needs gettext) to update `po/oeffi-ng.pot` and merge it into every `.po` file. To add a language, copy the template to `po/<language>.po`, for example `po/fr.po`, and translate it.

## License

GNU General Public License v3.0 or later, like Öffi NG. See [LICENSE](LICENSE).
