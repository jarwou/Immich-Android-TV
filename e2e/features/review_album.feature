Feature: Sort video clips into existing albums from the TV

  Scenario: Cancel safely, then add two clips to an album without uploading or deleting them
    Given the Immich test server has an album "Album Review Source" with two distinct review videos
    And the Immich test server has an empty review destination "Keepers"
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
    And I open the slideshow from album "Album Review Source"
    And I open the slideshow controls bar
    And I open the review album picker
    And I press the "back" key
    Then the review destination contains 0 original review clips
    And the review album button has focus
    When I open the review album picker
    And I choose review destination "Keepers"
    Then the review destination contains 1 original review clips
    And the review album button has focus
    When I open the review album picker
    And I choose review destination "Keepers"
    Then the review destination contains 2 original review clips
