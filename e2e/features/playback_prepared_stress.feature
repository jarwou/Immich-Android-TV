Feature: Prepared 1080p playback without a concurrent real-time encoder

  Scenario: Watch prepared 1080p 60 and 30 fps clips without freezing or slowing down
    Given the Immich test server uses the stress-test live streaming profile
    And the Immich test server has an album "Prepared 1080p Stress" with prepared 1080p stress clips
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
    And I clear live video playback logs
    And I open the slideshow from album "Prepared 1080p Stress"
    And I open the slideshow controls bar
    Then the first stress clip is playing at normal speed
    And the stress clip moves smoothly for eight seconds
    When I switch to the other stress clip
    Then the stress clip moves smoothly for eight seconds
    And the prepared stress profile remained active
    When I press the "back" key 1 times
    And I press the "back" key 1 times
    Then I collect decoder metrics from the test device
