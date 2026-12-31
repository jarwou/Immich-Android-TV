Feature: Portrait live video with missing stream rotation

  # Matches an Intel QSV 4K portrait source whose live 1080p HLS init has no display matrix.
  # The asset metadata is genuine Immich metadata; only the transcode bytes are prepared.

  Scenario Outline: Restore the source orientation on live HLS that lost its display matrix
    Given the Immich test server has 1080p live video enabled without offline transcoding
    And the Immich server has album "Sideways Live Portrait" with a sideways 1080p HLS stream for portrait orientation <orientation>
    And the app is signed in to the Immich server
    When I open Settings from the navigation rail
    And I toggle "settings_category_VIEW"
    And I toggle "pref_row_view_slideshow"
    And I toggle "pref_row_view_slideshow_display"
    And I toggle "pref_row_slider_live_video"
    And I press the "back" key 3 times
    And I clear live video playback logs
    And I open the slideshow from album "Sideways Live Portrait"
    Then the live player has rendered a first frame
    And the live player reports a 1920 by 1080 video
    And the vertical video plays upright with <colours>
    And the video is drawn on a TextureView
    And the player requested the prepared sideways HLS video
    And live video playback did not fall back to normal playback

    Examples:
      | orientation | colours           |
      | 6           | blue above orange |
      | 8           | orange above blue |
