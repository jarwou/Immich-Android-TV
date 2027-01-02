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
    And I pause the review video
    And I select video quality "Auto (prefer native 4K)"
    And I <resume action>
    And I press the "back" key
    Then the native attempt falls back to rendered 1080p HLS after "<reason>"
    And the labelled landscape video "normal" renders upright moving frames

    Examples:
      | failure | reason                        | resume action                                    |
      | error   | ERROR_CODE_IO_BAD_HTTP_STATUS | resume the review video                          |
      | stall   | no rendered native frame      | start, pause and resume the stalled native video |

  Scenario: Explicit original decodes the native 4K source instead of live HLS
    Given the Immich test server has 1080p live video enabled without offline transcoding
    And the Immich server has album "Native Quality" with landscape rotation case "quality-native-30"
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
    And I pause the review video
    And I select video quality "Original"
    And I resume the review video
    And I press the "back" key
    Then the selected original decodes at 3840 by 2160
    And the labelled landscape video "quality-native-30" renders upright moving frames

  Scenario: Auto rejects an unsupported 4K60 native track and renders 1080p HLS
    Given the Immich test server has 1080p live video enabled without offline transcoding
    And the Immich server has album "Unsupported Native" with landscape rotation case "normal"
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
    And I open the slideshow from album "Unsupported Native"
    Then the live player has rendered a first frame
    When I open the slideshow controls bar
    And I pause the review video
    And I select video quality "Auto (prefer native 4K)"
    And I resume the review video
    And I press the "back" key
    Then the native attempt falls back to rendered 1080p HLS after "unsupported video track"
    And the labelled landscape video "normal" renders upright moving frames

  Scenario: Supported Auto preserves native 4K across clips and permits a manual Live override
    Given the Immich test server has 1080p live video enabled without offline transcoding
    And the Immich server has album "Quality Switching" with two supported native quality clips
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
    And I open the slideshow from album "Quality Switching"
    Then the live player has rendered a first frame
    When I open the slideshow controls bar
    And I pause the review video
    And I cycle the playback speed to "0.5×"
    And I set timeline scrubbing to "Off"
    And I switch paused quality from "Live transcode" to "Auto (prefer native 4K)" retaining review state
    And I resume the review video
    And I press the "back" key
    Then Auto decodes supported 4K with 1 distinct original assets requested
    And the labelled landscape video "quality-native-30" renders upright moving frames
    When I clear live video playback logs
    And I press the "right" key
    Then Auto decodes supported 4K with 2 distinct original assets requested
    When I open the slideshow controls bar
    Then video quality "Auto 4K, 3840 × 2160" keeps the review options
    And video playback advances at about 0.5 times normal speed
    When I pause the review video
    And I switch paused quality from "Auto (prefer native 4K)" to "Live transcode" retaining review state
    And I resume the review video
    And I press the "back" key
    Then explicit Live decodes 1080p without trying another native route
    And the labelled landscape video "quality-native-30" renders upright moving frames
    When I clear live video playback logs
    And I press the "left" key
    Then explicit Live decodes 1080p without trying another native route
    When I open the slideshow controls bar
    Then video quality "Live, 1920 × 1080" keeps the review options
