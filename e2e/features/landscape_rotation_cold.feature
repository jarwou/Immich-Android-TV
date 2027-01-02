Feature: Cold manual transition between landscape clips

  Scenario: Display the new clip poster during a cold manual transition
    Given the Immich test server has 1080p live video enabled without offline transcoding
    And the Immich server has album "Landscape Cold Switch" with a cold next landscape clip
    And the app is signed in to the Immich server
    When I open Settings from the navigation rail
    And I toggle "settings_category_VIEW"
    And I toggle "pref_row_view_slideshow"
    And I toggle "pref_row_view_slideshow_display"
    And I toggle "pref_row_slider_live_video"
    And I press the "back" key 3 times
    And I clear live video playback logs
    And I open the slideshow from album "Landscape Cold Switch"
    Then the live player has rendered a first frame
    And the live player reports a 1920 by 1080 video
    When I select the cold next landscape clip
    Then the distinct destination preview is visible before its first delayed segment
    And the live player has rendered a first frame
    And the live player reports a 1920 by 1080 video
    And both landscape clips requested their own HLS media
    And live video playback did not fall back to normal playback
    And the labelled landscape video "startup-switch-delayed" renders upright moving frames
