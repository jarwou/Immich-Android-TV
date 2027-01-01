Feature: Slow motion and fine video scrubbing

  Scenario: Review a 4K60 live-transcoded clip with frame stepping and fixed-speed scrubbing
    Given the Immich test server has 1080p live video enabled without offline transcoding
    And the Immich test server has an album "4K60 Review" containing a 4K 60 fps test clip
    And the server can supply an HLS playlist for the seeded video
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
    And I toggle "pref_row_slider_dpad_seek_in_video"
    And I press the "back" key 3 times
    And I clear live video playback logs
    And I open the slideshow from album "4K60 Review"
    And I wait for the live 1080p review clip to start
    And I open the slideshow controls bar
    And I pause the review video
    Then the seek bar moves forward and backward one frame at 60 fps while paused
    And the remote D-pad moves forward and backward by 500 milliseconds while paused
    When I cycle the playback speed to "0.5×"
    Then the seek bar moves forward and backward one frame at 60 fps while paused
    And fine scrubbing crosses a colour transition accurately in both directions
    And holding the seek bar arrows moves the video and leaves it paused
    And the centre button toggles playback while the seek bar stays focused
    And the remote D-pad moves forward and backward by 500 milliseconds while paused
    When I resume the review video
    Then video playback advances at about 0.5 times normal speed
    When I pause the review video
    And I cycle the playback speed to "0.25×"
    Then the seek bar moves forward and backward one frame at 60 fps while paused
    When I resume the review video
    Then video playback advances at about 0.25 times normal speed
    When I pause the review video
    And I cycle the playback speed to "1×"
    Then live video playback did not fall back to normal playback

  Scenario: Retain slow motion speed across different review clips
    Given the Immich test server has an album "Speed Review" with two distinct review videos
    And the app is signed in to the Immich server
    When I open Settings from the navigation rail
    And I toggle "settings_category_VIEW"
    And I toggle "pref_row_view_slideshow"
    And I toggle "pref_row_view_slideshow_display"
    And I toggle "pref_row_slider_auto_hide_controls"
    And I press the "down" key 6 times
    Then "pref_option_slider_auto_hide_controls=30" has focus
    When I press the "center" key
    And I toggle "pref_row_slider_dpad_seek_in_video"
    And I press the "back" key 3 times
    And I open the slideshow from album "Speed Review"
    And I open the slideshow controls bar
    And I pause the review video
    And I cycle the playback speed to "0.5×"
    And I set timeline scrubbing to "Off"
    And I move to the "next" review clip keeping "0.5×" speed
    Then timeline scrubbing remains "Off"
    When I set timeline scrubbing to "On"
    Then video playback advances at about 0.5 times normal speed
    When I cycle the playback speed to "0.25×"
    And I move to the "previous" review clip keeping "0.25×" speed
    Then timeline scrubbing remains "On"
    And video playback advances at about 0.25 times normal speed
    When I cycle the playback speed to "1×"
    And I move to the "next" review clip keeping "1×" speed
    Then video playback advances at about 1.0 times normal speed
    And double-pressing the hidden remote arrows moves to the previous and next clip

  Scenario Outline: Verify rendered forward and reverse frames at different source frame rates
    Given the Immich test server has an album "Frame Review <fps>" with a <fps> fps frame-number video
    And the app is signed in to the Immich server
    When I open Settings from the navigation rail
    And I toggle "settings_category_VIEW"
    And I toggle "pref_row_view_slideshow"
    And I toggle "pref_row_view_slideshow_display"
    And I toggle "pref_row_slider_auto_hide_controls"
    And I press the "down" key 6 times
    Then "pref_option_slider_auto_hide_controls=30" has focus
    When I press the "center" key
    Then "pref_row_slider_auto_hide_controls" has focus
    When I press the "down" key 6 times
    Then "pref_row_slider_scrub_speed" has focus
    When I press the "center" key
    And I press the "up" key 2 times
    Then "pref_option_slider_scrub_speed=50" has focus
    When I press the "center" key
    Then "pref_row_slider_scrub_speed" shows "0.5×"
    When I press the "back" key 3 times
    And I open the slideshow from album "Frame Review <fps>"
    And I open the slideshow controls bar
    And I pause the review video
    Then the seek bar moves forward and backward one frame at <fps> fps while paused
    And each forward and backward timeline tap renders the neighbouring numbered frame
    When I cycle the playback speed to "0.5×"
    And I cycle the playback speed to "0.25×"
    Then each forward and backward timeline tap renders the neighbouring numbered frame
    And holding the seek bar arrows moves the video and leaves it paused
    And holding each timeline arrow at half speed renders several moving previews before release

    Examples:
      | fps |
      | 30  |
      | 60  |

  Scenario: D-pad seeking off preserves normal clip navigation while the timeline supports frame stepping
    Given the Immich test server has an album "D-pad Navigation" with two distinct review videos
    And the app is signed in to the Immich server
    When I open Settings from the navigation rail
    And I toggle "settings_category_VIEW"
    And I toggle "pref_row_view_slideshow"
    And I toggle "pref_row_view_slideshow_display"
    And I toggle "pref_row_slider_auto_hide_controls"
    And I press the "down" key 6 times
    Then "pref_option_slider_auto_hide_controls=30" has focus
    When I press the "center" key
    And I press the "back" key 3 times
    And I open the slideshow from album "D-pad Navigation"
    And I open the slideshow controls bar
    Then single-pressing the hidden remote arrows moves to the next and previous clip
    When I pause the review video
    Then the seek bar moves forward and backward one frame at 30 fps while paused

  Scenario: Switch off precision scrubbing to navigate a thirty-minute clip quickly and switch back
    Given the Immich test server has an album "Long Review" with a thirty-minute review video
    And the app is signed in to the Immich server
    When I open Settings from the navigation rail
    And I toggle "settings_category_VIEW"
    And I toggle "pref_row_view_slideshow"
    And I toggle "pref_row_view_slideshow_display"
    And I toggle "pref_row_slider_auto_hide_controls"
    And I press the "down" key 6 times
    Then "pref_option_slider_auto_hide_controls=30" has focus
    When I press the "center" key
    And I press the "back" key 3 times
    And I open the slideshow from album "Long Review"
    And I open the slideshow controls bar
    And I pause the review video
    And I cycle the playback speed to "0.5×"
    And I set timeline scrubbing to "Off"
    Then ten coarse timeline taps move fifteen minutes while paused
    When I set timeline scrubbing to "On"
    Then the seek bar moves forward and backward one frame at 30 fps while paused
    When I resume the review video
    Then video playback advances at about 0.5 times normal speed
