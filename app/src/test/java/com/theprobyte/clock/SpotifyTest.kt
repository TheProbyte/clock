package com.theprobyte.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Spotify links as they're copied, kept as Spotify's own address. */
class SpotifyTest {
    @Test fun linksAreRead() {
        assertEquals("spotify:track:4uLU6hMCjMI75M1A2tKUQC", Spotify.parse("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=abc123"))
        assertEquals("spotify:track:4uLU6hMCjMI75M1A2tKUQC", Spotify.parse("Listen to this https://open.spotify.com/intl-de/track/4uLU6hMCjMI75M1A2tKUQC"))
        assertEquals("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M", Spotify.parse("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"))
        assertEquals("spotify:album:1DFixLWuPkv3KT3TnV35m3", Spotify.parse("spotify:album:1DFixLWuPkv3KT3TnV35m3"))
        assertEquals("https://spotify.link/AbCdEf123", Spotify.parse("http://spotify.link/AbCdEf123"))
        assertNull(Spotify.parse("https://example.com/track/4uLU6hMCjMI75M1A2tKUQC"))
        assertNull(Spotify.parse("good morning"))
    }

    @Test fun kindsInWords() {
        assertEquals("A Spotify song", Spotify.kindWords("spotify:track:x"))
        assertEquals("A Spotify playlist", Spotify.kindWords("spotify:playlist:x"))
        assertEquals("A Spotify song", Sounds.nameOf("spotify:track:x", ""))
        assertEquals("Morning song", Sounds.nameOf("spotify:track:x", "Morning song"))
    }
}
