Feature: Quickly move videos to Trash

  Scenario: One press moves a clip to Trash and the next clip can be trashed without reopening the viewer
    Given the Immich test server has an album "Clip sorting test" with two disposable videos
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
    When I press the "back" key 3 times
    And I open the slideshow from album "Clip sorting test"
    And I open the slideshow controls bar
    And I select the Move to Trash button
    Then exactly one seeded video is in Trash
    And the next video has the Move to Trash button focused
    When I press the "center" key
    Then both seeded videos are in Trash and the album grid is visible
    And both videos can be restored from Trash
