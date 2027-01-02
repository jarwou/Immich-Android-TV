Feature: Explicit video quality and safe Auto fallback

  Scenario Outline: Recover from an unavailable native original with <failure>
    Given the Immich test server has 1080p live video enabled without offline transcoding
    And the Immich server has album "Native Fallback" with native original "<failure>" rejection
    And the app is signed in to the Immich server
    When I open Settings from the navigation rail
    And I toggle "settings_category_VIEW"
    And I toggle "pref_row_view_slideshow"
    And I toggle "pref_row_view_slideshow_display"
    And I toggle "pref_row_slider_auto_hide_controls"
    And I press the "down" key 6 times
    Then "pref_option_slider_auto_hide_controls=30" has focus
    When I press the "center" key
    Then "pref_row_slider_auto_hide_controls" shows "30 seconds"
    When I toggle "pref_row_slider_live_video"
    And I press the "back" key 3 times
    And I clear live video playback logs
    And I open the slideshow from album "Native Fallback"
    Then the live player has rendered a first frame
    When I open the slideshow controls bar
    And I select video quality "Auto (prefer native 4K)"
    Then the native attempt falls back to rendered 1080p HLS
    And the labelled landscape video "normal" renders upright moving frames

    Examples:
      | failure |
      | error   |
      | stall   |

  Scenario: Explicit original decodes the native 4K source instead of live HLS
    Given the Immich test server has 1080p live video enabled without offline transcoding
    And the Immich server has album "Native Quality" with landscape rotation case "normal"
    And the app is signed in to the Immich server
    When I open Settings from the navigation rail
    And I toggle "settings_category_VIEW"
    And I toggle "pref_row_view_slideshow"
    And I toggle "pref_row_view_slideshow_display"
    And I toggle "pref_row_slider_auto_hide_controls"
    And I press the "down" key 6 times
    Then "pref_option_slider_auto_hide_controls=30" has focus
    When I press the "center" key
    Then "pref_row_slider_auto_hide_controls" shows "30 seconds"
    When I toggle "pref_row_slider_live_video"
    And I press the "back" key 3 times
    And I clear live video playback logs
    And I open the slideshow from album "Native Quality"
    Then the live player has rendered a first frame
    When I open the slideshow controls bar
    And I select video quality "Original"
    Then the selected original decodes at 3840 by 2160
    And the labelled landscape video "normal" renders upright moving frames
