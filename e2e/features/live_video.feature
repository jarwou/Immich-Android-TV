Feature: Live video playback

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
    Then live video playback fell back to normal playback
    And the vertical video plays upright with blue above orange

  Scenario: Play a video using Immich real-time HLS transcoding
    Given the Immich test server has live video enabled
    And the Immich server has an album "Vertical Live" with a vertical video it serves unchanged
    And the server can supply an HLS playlist for the seeded video
    And the app is signed in to the Immich server
    When I open Settings from the navigation rail
    And I toggle "settings_category_VIEW"
    And I toggle "pref_row_view_slideshow"
    And I toggle "pref_row_view_slideshow_display"
    And I toggle "pref_row_slider_live_video"
    And I press the "back" key 3 times
    And I clear live video playback logs
    And I open the slideshow from album "Vertical Live"
    Then the live player has rendered a first frame
    And the vertical video plays upright with blue above orange
    And live video playback did not fall back to normal playback
    And I press the "back" key 1 times

  Scenario: Live HLS plays a 4K 60 fps clip without a stored transcode
    Given the Immich test server has 1080p live video enabled without offline transcoding
    And the Immich test server has an album "4K60 Live" containing a 4K 60 fps test clip
    And the server can supply an HLS playlist for the seeded video
    And the app is signed in to the Immich server
    When I open Settings from the navigation rail
    And I toggle "settings_category_VIEW"
    And I toggle "pref_row_view_slideshow"
    And I toggle "pref_row_view_slideshow_display"
    And I toggle "pref_row_slider_live_video"
    And I press the "back" key 3 times
    And I clear live video playback logs
    And I open the slideshow from album "4K60 Live"
    Then the live test clip changes colours during playback
    And the live player reports a 1920 by 1080 video
    And live video playback did not fall back to normal playback
    And I press the "back" key 1 times
