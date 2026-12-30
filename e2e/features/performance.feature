Feature: Android TV UI performance

  # Opt-in benchmark; repeat each build on the same isolated emulator.
  @slow
  Scenario: Navigate and scroll a moderately sized album with warm thumbnails
    Given the performance test library has 96 photos
    And the app starts unauthenticated
    When I choose to sign in by API key
    And I enter the Immich server URL and API key
    Then I land on the home screen
    When I benchmark screen navigation
    And I benchmark scrolling the performance album
    Then I save the Android UI performance measurements
