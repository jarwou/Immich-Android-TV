Feature: Adjacent clip preloading during a live video slideshow

  Scenario: Prepare the next 4K-derived video before automatically advancing
    Given the Immich test server uses the stress-test live streaming profile
    And the Immich test server has an album "Moving 4K Stress" with moving 4K AVC and HEVC clips
    And all live segments for the seeded stress clips have been prepared and cached
    And the app is signed in to the Immich server
    When I open Settings from the navigation rail
    And I toggle "settings_category_VIEW"
    And I toggle "pref_row_view_slideshow"
    And I toggle "pref_row_view_slideshow_display"
    And I toggle "pref_row_slider_auto_hide_controls"
    And I press the "down" key 6 times
    Then "pref_option_slider_auto_hide_controls=30" has focus
    When I press the "center" key
    And I toggle "pref_row_slider_live_video"
    And I press the "back" key 3 times
    And I clear live video playback logs
    And I open the slideshow from album "Moving 4K Stress"
    And I open the slideshow controls bar
    Then the first stress clip is playing at normal speed
    When I refresh the slideshow controls for measurement
    And I press the slideshow button "forward"
    Then the next live slideshow clip is preloaded before selection
    And the slideshow reuses that prepared clip
    And the slideshow reaches "2/2"
    And the prepared clip displays its decoded frame within two seconds of selection
    When I refresh the slideshow controls for measurement
    Then the first stress clip is playing at normal speed
    And the stress clip moves smoothly for eight seconds
    And the live stress profile remained active
    And the player requested cached HLS segments for both stress clips
    When I press the "back" key 1 times
    And I press the "back" key 1 times
    Then I collect decoder metrics from the test device
