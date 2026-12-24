/* Gives the watch the location of the phone, so that Öffi NG needs no location permission of its own.
 * All other messages of the watch are for Öffi NG, which receives them through PebbleKit Android. */

/* Keep in sync with src/c/protocol.h. */
var KEY_REQUEST = 1;
var KEY_LATITUDE = 6;
var KEY_LONGITUDE = 7;
var KEY_REPLY = 10;
var REQUEST_LOCATION = 8;
var REPLY_LOCATION = 7;

function reply(position) {
  var message = {};
  message[KEY_REPLY] = REPLY_LOCATION;
  if (position) {
    message[KEY_LATITUDE] = Math.round(position.coords.latitude * 1e6);
    message[KEY_LONGITUDE] = Math.round(position.coords.longitude * 1e6);
  }
  Pebble.sendAppMessage(message, null, function () {
    console.log('could not send the location to the watch');
  });
}

Pebble.addEventListener('appmessage', function (event) {
  if (event.payload[KEY_REQUEST] !== REQUEST_LOCATION) {
    return;
  }
  navigator.geolocation.getCurrentPosition(reply, function (error) {
    console.log('no location: ' + error.message);
    reply(null);
  }, { enableHighAccuracy: true, maximumAge: 60000, timeout: 10000 });
});
