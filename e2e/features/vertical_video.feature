Feature: Vertical video playback

  # The fixtures are blue above orange, stored sideways with a 90 degree rotation flag as phones do.
  # Swapped chroma planes would show orange above blue; an ignored flag would show them side by side.

  Scenario: Play a vertical video that the server transcodes to upright frames
    Given the Immich server has an album "Vertical Transcoded" with a vertical video it transcodes
    And the app is signed in to the Immich server
    When I open the slideshow from album "Vertical Transcoded"
    Then the vertical video plays upright with blue above orange
    And the video is drawn on a SurfaceView

  Scenario: Play a vertical video that the server sends with a rotation flag
    Given the Immich server has an album "Vertical Original" with a vertical video it serves unchanged
    And the app is signed in to the Immich server
    When I open the slideshow from album "Vertical Original"
    Then the vertical video plays upright with blue above orange
    And the video is drawn on a TextureView

  # The emulator shows the right colours, so turning the correction on has to swap them.
  Scenario: The colour correction for vertical videos can be turned on in the settings
    Given the Immich server has an album "Vertical Corrected" with a vertical video it serves unchanged
    And the app is signed in to the Immich server
    When I open Settings from the navigation rail
    And I toggle "settings_category_VIEW"
    And I toggle "pref_row_view_slideshow"
    And I toggle "pref_row_view_slideshow_display"
    And I toggle "pref_row_slider_correct_vertical_video_colors"
    And I press the "back" key 3 times
    And I open the slideshow from album "Vertical Corrected"
    Then the vertical video plays upright with orange above blue

  Scenario: Live streaming preference falls back when the server cannot provide HLS
    Given the Immich test server has live video disabled
    And the Immich server has an album "Vertical Live Fallback" with a vertical video it serves unchanged
    And the app is signed in to the Immich server
    When I open Settings from the navigation rail
    And I toggle "settings_category_VIEW"
    And I toggle "pref_row_view_slideshow"
    And I toggle "pref_row_view_slideshow_display"
    And I toggle "pref_row_slider_live_video"
    And I press the "back" key 3 times
    And I clear live video playback logs
    And I open the slideshow from album "Vertical Live Fallback"
    Then the vertical video plays upright with blue above orange
    And live video playback fell back to normal playback

  Scenario: Play a video using Immich real-time HLS transcoding
    Given the Immich test server has live video enabled
    And the Immich server has an album "Vertical Live" with a vertical video it serves unchanged
    And the app is signed in to the Immich server
    When I open Settings from the navigation rail
    And I toggle "settings_category_VIEW"
    And I toggle "pref_row_view_slideshow"
    And I toggle "pref_row_view_slideshow_display"
    And I toggle "pref_row_slider_live_video"
    And I press the "back" key 3 times
    And I clear live video playback logs
    And I open the slideshow from album "Vertical Live"
    Then the vertical video plays upright with blue above orange
    And live video playback did not fall back to normal playback
