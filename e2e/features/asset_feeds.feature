Feature: Compose asset feeds

  Scenario: Cycle the Photos sort chip, open the first asset in the slideshow, and return to it
    Given the Immich server has 6 loose photos
    And the app is signed in to the Immich server
    When I open the "PHOTOS" feed from the navigation rail
    Then "asset_feed_PHOTOS" is visible
    When I press the "right" key
    Then "asset_feed_play" has focus
    When I press the "right" key
    Then "asset_feed_shuffle" has focus
    When I press the "right" key
    Then "asset_feed_sort_chip" has focus
    When I press the "center" key
    Then "asset_feed_sort_chip" shows "Oldest first"
    When I press the "center" key
    Then "asset_feed_sort_chip" shows "Newest first"
    When I focus the first asset in the feed
    And I remember the focused element
    And I open the first asset in the feed
    Then "asset_feed_PHOTOS" is not visible
    When I press the "back" key
    Then "asset_feed_PHOTOS" is visible
    And the remembered element has focus again

  Scenario: Browse only videos and open a clip in the native slideshow
    Given the Immich server has 6 loose photos
    And the Immich test server has an album "Videos Feed" with two distinct review videos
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
    And I open the "VIDEOS" feed from the navigation rail
    Then "asset_feed_VIDEOS" is visible
    And the videos feed contains the seeded videos but no seeded photos
    And "asset_feed_filter_chip" is not visible
    And "asset_feed_sort_chip" is visible
    And "asset_feed_shuffle" is visible
    When I open the first asset in the feed
    Then "asset_feed_VIDEOS" is not visible
    When I open the slideshow controls bar
    Then video playback advances at about 1.0 times normal speed
    When I press the "back" key
    And I press the "back" key
    Then "asset_feed_VIDEOS" is visible

  Scenario: Reshuffle the Random feed
    Given the Immich server has 6 loose photos
    And the app is signed in to the Immich server
    When I open the "RANDOM" feed from the navigation rail
    Then "asset_feed_RANDOM" is visible
    When I press the "right" key
    Then "asset_feed_play" has focus
    When I press the "right" key
    Then "asset_feed_reshuffle" has focus
    When I press the "center" key
    Then "asset_feed_RANDOM" is visible

  Scenario: Partners explains partner sharing when nobody shares a library
    Given the app is signed in to the Immich server
    When I open the "PARTNERS" feed from the navigation rail
    Then "partners_screen" is visible
    And the partners empty message is shown
