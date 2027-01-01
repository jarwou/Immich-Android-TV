Feature: Landscape 180-degree rotation on phone footage

  # Real 4K60 source files carry a display matrix and labelled asymmetric pixels.
  # The prepared controls distinguish retained, baked and lost matrices. The
  # server controls use genuine Immich HLS output, inspected before playback.
  # All cases must display upright moving frames, even when metadata is identical.

  Scenario Outline: Display an upright landscape live clip for <mode>
    Given the Immich test server has 1080p live video enabled without offline transcoding
    And the Immich server has album "Landscape Rotation" with landscape rotation case "<mode>"
    And the app is signed in to the Immich server
    When I open Settings from the navigation rail
    And I toggle "settings_category_VIEW"
    And I toggle "pref_row_view_slideshow"
    And I toggle "pref_row_view_slideshow_display"
    And I toggle "pref_row_slider_live_video"
    And I press the "back" key 3 times
    And I clear live video playback logs
    And I open the slideshow from album "Landscape Rotation"
    Then the live player has rendered a first frame
    And the live player reports a 1920 by 1080 video
    And the landscape player actually requested the HLS media
    And live video playback did not fall back to normal playback
    And the labelled landscape video "<mode>" renders upright moving frames

    Examples:
      | mode          |
      | normal        |
      | retained      |
      | baked         |
      | server-normal |
      | server-180    |
      | lost          |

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

  Scenario: Show the clip preview while cold 4K-to-1080p media is unavailable
    Given the Immich test server has 1080p live video enabled without offline transcoding
    And the Immich server has album "Landscape Startup" with landscape rotation case "startup-delayed"
    And the app is signed in to the Immich server
    When I open Settings from the navigation rail
    And I toggle "settings_category_VIEW"
    And I toggle "pref_row_view_slideshow"
    And I toggle "pref_row_view_slideshow_display"
    And I toggle "pref_row_slider_live_video"
    And I press the "back" key 3 times
    And I clear live video playback logs
    And I open the slideshow from album "Landscape Startup"
    Then the upright preview is visible before the first delayed live frame
    And the live player has rendered a first frame
    And the live player reports a 1920 by 1080 video
    And the landscape player actually requested the HLS media
    And live video playback did not fall back to normal playback
    And the labelled landscape video "startup-delayed" renders upright moving frames
