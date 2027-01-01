Feature: Original landscape video on 4K and 1080p decoder paths

  # Identical labelled 4K60 sources exercise both SurfaceView (normal) and
  # TextureView (180-degree display matrix). The 1080p rotated control isolates size.

  Scenario: Display a normal landscape original at 4K60 as a surface control
    Given the Immich test server has 1080p live video enabled without offline transcoding
    And the Immich server has album "Landscape Normal Direct" with landscape rotation case "direct-normal"
    And the app is signed in to the Immich server
    When I clear live video playback logs
    And I open the slideshow from album "Landscape Normal Direct"
    Then the direct landscape player has rendered a visible decoded frame
    And the labelled landscape video "direct-normal" renders upright moving frames
    And the landscape video preferred direct playback

  Scenario: Display an upright 180-degree landscape original directly
    Given the Immich test server has 1080p live video enabled without offline transcoding
    And the Immich server has album "Landscape Original" with landscape rotation case "direct-180"
    And the app is signed in to the Immich server
    When I clear live video playback logs
    And I open the slideshow from album "Landscape Original"
    Then the direct landscape player has rendered a visible decoded frame
    And the labelled landscape video "direct-180" renders upright moving frames
    And the landscape video preferred direct playback

  Scenario: Display an upright 180-degree original at 1080p as a decoder control
    Given the Immich test server has 1080p live video enabled without offline transcoding
    And the Immich server has album "Landscape Direct Control" with landscape rotation case "direct-1080"
    And the app is signed in to the Immich server
    When I open Settings from the navigation rail
    And I toggle "settings_category_VIEW"
    And I toggle "pref_row_view_slideshow"
    And I toggle "pref_row_view_slideshow_display"
    And I toggle "pref_row_slider_force_original_video"
    And I press the "back" key 3 times
    And I clear live video playback logs
    And I open the slideshow from album "Landscape Direct Control"
    Then the direct landscape player has rendered a visible decoded frame
    And the labelled landscape video "direct-1080" renders upright moving frames
    And the landscape video preferred direct playback

