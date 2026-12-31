Feature: Offers & Commerce Deals microservice API verification

  Background:
    * url baseUrl

  Scenario: Unauthenticated offers calls fail 401/403 and authenticated users list categories & businesses
    * configure headers = null
    Given path '/api/offers/categories'
    When method GET
    Then match [401, 403] contains responseStatus

    Given path '/api/offers/categories'
    And header Authorization = 'Bearer ' + residentToken
    When method GET
    Then status 200

    Given path '/api/offers/businesses'
    And header Authorization = 'Bearer ' + residentToken
    When method GET
    Then status 200

    Given path '/api/offers/demands'
    And header Authorization = 'Bearer ' + residentToken
    When method GET
    Then status 200
