package com.manacommunity.offers.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.common.model.Community;
import com.manacommunity.common.security.JwtTokenProvider;
import com.manacommunity.common.user.model.AppUser;
import com.manacommunity.offers.entity.CommunityOfferEntity;
import com.manacommunity.offers.repository.BusinessRepository;
import com.manacommunity.offers.repository.CommunityOfferRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Drives the HTTP API with real tokens; each test uses communities of its own. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OffersTenantIsolationTest {

    private static final String API = "/api/offers";
    private static final AtomicLong IDS = new AtomicLong(1000);
    private static final String KYC = "{\"gstin\":\"GST1\",\"bankAccountNumber\":\"000111\",\"bankIfscCode\":\"IFSC1\",\"bankAccountHolder\":\"H\"}";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JwtTokenProvider tokens;
    @Autowired private CommunityOfferRepository offers;
    @Autowired private BusinessRepository businesses;

    private long own;
    private long other;
    private AppUser residentUser;
    private String resident;
    private String neighbour;
    private String owner;
    private String admin;
    private String outsider;
    private String platform;

    @BeforeEach
    void setUp() {
        own = IDS.incrementAndGet();
        other = IDS.incrementAndGet();
        residentUser = user("RESIDENT", own);
        resident = tokens.generateToken(residentUser);
        neighbour = token("RESIDENT", own);
        owner = token("RESIDENT", own);
        admin = token("COMMUNITY_ADMIN", own);
        outsider = token("COMMUNITY_ADMIN", other);
        platform = token("SUPER_ADMIN", IDS.incrementAndGet());
    }

    @Test
    void everythingNeedsAnAccessToken() throws Exception {
        for (String path : List.of("/deals", "/businesses", "/categories", "/coupons", "/demands", "/market-events",
                "/settlements", "/admin/analytics", "/deals/my-claims")) {
            mvc.perform(get(API + path)).andExpect(status().isUnauthorized());
            mvc.perform(as(tokens.generateRefreshToken(residentUser), get(API + path))).andExpect(status().isUnauthorized());
        }
        mvc.perform(as(resident, get(API + "/categories"))).andExpect(status().isOk());
    }

    @Test
    void sampleMerchantsAreNotAddedByDefault() {
        assertTrue(businesses.findAll().stream().noneMatch(business -> business.getOwnerUserId() == null));
    }

    @Test
    void onlyThePlatformRunsMerchantsAndPayouts() throws Exception {
        String business = verifiedBusiness();
        for (MockHttpServletRequestBuilder request : List.of(
                get(API + "/settlements"),
                get(API + "/settlements/commissions"),
                get(API + "/settlements/business/" + business),
                get(API + "/settlements/commissions/business/" + business),
                get(API + "/businesses/" + business + "/campaign-analytics"),
                get(API + "/admin/campaign-analytics"),
                get(API + "/admin/businesses/pending-verification"),
                post(API + "/admin/maintenance/expire-outdated"),
                post(API + "/admin/businesses/" + business + "/status").param("status", "VERIFIED"),
                body(post(API + "/admin/businesses/" + business + "/verify"), "{\"status\":\"VERIFIED\",\"commissionRatePct\":0}"),
                body(post(API + "/settlements/generate"), "{}"),
                body(post(API + "/settlements/none/process"), "{\"payoutReference\":\"UTR\"}"),
                body(post(API + "/businesses/" + business + "/kyc"), KYC))) {
            mvc.perform(as(admin, request)).andExpect(status().isForbidden());
        }
        mvc.perform(as(owner, get(API + "/settlements/business/" + business))).andExpect(status().isOk());
        mvc.perform(as(platform, get(API + "/settlements"))).andExpect(status().isOk());
    }

    @Test
    void bankAndTaxDetailsAreForTheOwnerOnly() throws Exception {
        String business = verifiedBusiness();
        String url = API + "/businesses/" + business;
        mvc.perform(as(owner, get(url))).andExpect(jsonPath("$.bankAccountNumber").value("000111"));
        for (String token : List.of(resident, admin)) {
            mvc.perform(as(token, get(url))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.name").value("Shop"))
                    .andExpect(jsonPath("$.bankAccountNumber").value(nullValue()))
                    .andExpect(jsonPath("$.gstin").value(nullValue()))
                    .andExpect(jsonPath("$.commissionRatePct").value(nullValue()));
        }
        String list = mvc.perform(as(resident, get(API + "/businesses"))).andReturn().getResponse().getContentAsString();
        assertTrue(list.contains(business));
        assertFalse(list.contains("000111"));
    }

    @Test
    void merchantsPublishOnlyOnceVerifiedAndOnlyWhereApproved() throws Exception {
        JsonNode registered = send(owner, post(API + "/businesses"), "{\"name\":\"Shop\",\"categoryId\":\"c\",\"ownerUserId\":1}", 201);
        assertNotEquals(1L, registered.get("ownerUserId").asLong());
        String unverified = registered.get("id").asText();
        send(owner, post(API + "/deals"), offerBody(unverified, ""), 409);

        String business = verifiedBusiness();
        send(resident, post(API + "/deals"), offerBody(business, ""), 403);
        send(owner, post(API + "/deals"), offerBody(business, ",\"targetCommunityIds\":[" + other + "]"), 403);

        String id = send(owner, post(API + "/deals"),
                offerBody(business, ",\"featured\":true,\"commissionRateOverridePct\":0"), 201).get("id").asText();
        CommunityOfferEntity saved = offers.findById(id).orElseThrow();
        assertEquals(String.valueOf(own), saved.getTargetCommunityIds());
        assertNull(saved.getCommissionRateOverridePct());
        assertNotEquals(Boolean.TRUE, saved.getFeatured());
    }

    @Test
    void offersReachExactlyTheirCommunities() throws Exception {
        String offer = offer(verifiedBusiness());
        mvc.perform(as(resident, get(API + "/deals"))).andExpect(jsonPath("$[?(@.id=='" + offer + "')]", hasSize(1)));
        mvc.perform(as(outsider, get(API + "/deals"))).andExpect(jsonPath("$[?(@.id=='" + offer + "')]", hasSize(0)));
        mvc.perform(as(outsider, get(API + "/deals").param("categoryId", "c"))).andExpect(jsonPath("$[?(@.id=='" + offer + "')]", hasSize(0)));
        mvc.perform(as(outsider, get(API + "/deals").param("communityId", "" + own))).andExpect(status().isForbidden());
        mvc.perform(as(outsider, get(API + "/deals/" + offer))).andExpect(status().isForbidden());
        send(outsider, post(API + "/deals/claim"), "{\"offerId\":\"" + offer + "\"}", 403);

        // Community 1 is not community 10, 21 or 1001, although its digits appear in all of them.
        String digits = String.valueOf(own);
        String partOfOwn = token("RESIDENT", Long.parseLong(digits.substring(0, digits.length() - 1)));
        mvc.perform(as(partOfOwn, get(API + "/deals"))).andExpect(jsonPath("$[?(@.id=='" + offer + "')]", hasSize(0)));
        mvc.perform(as(partOfOwn, get(API + "/deals/" + offer))).andExpect(status().isForbidden());
    }

    @Test
    void managersModerateOnlyDealsLimitedToTheirCommunity() throws Exception {
        String business = verifiedBusiness();
        String local = offer(business);
        String everywhere = send(platform, post(API + "/deals"), offerBody(business, ""), 201).get("id").asText();
        assertNull(offers.findById(everywhere).orElseThrow().getTargetCommunityIds());

        for (String token : List.of(resident, outsider)) {
            mvc.perform(as(token, post(API + "/admin/deals/" + local + "/status").param("status", "PAUSED"))).andExpect(status().isForbidden());
        }
        mvc.perform(as(admin, post(API + "/admin/deals/" + everywhere + "/status").param("status", "PAUSED"))).andExpect(status().isForbidden());
        mvc.perform(as(admin, post(API + "/admin/deals/" + local + "/status").param("status", "PAUSED"))).andExpect(status().isOk());
        mvc.perform(as(resident, get(API + "/deals/" + local))).andExpect(status().isForbidden());
        mvc.perform(as(outsider, get(API + "/deals/" + everywhere))).andExpect(status().isOk());
    }

    @Test
    void vouchersBelongToTheClaimantAndAreRedeemedByTheMerchant() throws Exception {
        String offer = offer(verifiedBusiness());
        JsonNode claim = send(resident, post(API + "/deals/claim"),
                "{\"offerId\":\"" + offer + "\",\"residentUserId\":1,\"communityId\":" + other + ",\"residentName\":\"Someone Else\"}", 201);
        assertEquals(residentUser.getId(), claim.get("residentUserId").asLong());
        assertEquals(own, claim.get("communityId").asLong());
        assertEquals(residentUser.getFullName(), claim.get("residentName").asText());
        assertEquals("B-7", claim.get("unitNumber").asText());

        mvc.perform(as(resident, get(API + "/deals/my-claims"))).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(as(neighbour, get(API + "/deals/my-claims").param("residentUserId", "" + residentUser.getId())))
                .andExpect(jsonPath("$", hasSize(0)));

        String code = claim.get("redemptionCode").asText();
        String redeem = "{\"redemptionCode\":\"" + code + "\",\"billAmount\":100}";
        for (String token : List.of(resident, admin)) {
            send(token, post(API + "/deals/redeem"), redeem, 403);
            mvc.perform(as(token, post(API + "/deals/qr/verify").param("code", code))).andExpect(status().isForbidden());
        }
        mvc.perform(as(owner, post(API + "/deals/qr/verify").param("code", code))).andExpect(status().isOk());
        send(owner, post(API + "/deals/redeem"), redeem, 200);
        assertTrue(send(owner, post(API + "/deals/redeem"), redeem, -4).has("message"));

        mvc.perform(as(admin, get(API + "/admin/analytics"))).andExpect(jsonPath("$.totalRedemptions").value(1));
        mvc.perform(as(outsider, get(API + "/admin/analytics"))).andExpect(jsonPath("$.totalClaims").value(0));
        mvc.perform(as(outsider, get(API + "/admin/analytics").param("communityId", "" + own))).andExpect(status().isForbidden());
        mvc.perform(as(resident, get(API + "/admin/analytics"))).andExpect(status().isForbidden());
    }

    @Test
    void couponsStayInTheirCommunity() throws Exception {
        String code = "SAVE" + own;
        String coupon = "{\"code\":\"" + code + "\",\"title\":\"T\",\"discountType\":\"FLAT_AMOUNT\",\"discountValue\":10}";
        send(resident, post(API + "/coupons"), coupon, 403);
        assertEquals(own, send(admin, post(API + "/coupons"), coupon, 201).get("communityId").asLong());

        mvc.perform(as(resident, get(API + "/coupons"))).andExpect(jsonPath("$[?(@.code=='" + code + "')]", hasSize(1)));
        mvc.perform(as(outsider, get(API + "/coupons"))).andExpect(jsonPath("$[?(@.code=='" + code + "')]", hasSize(0)));
        String order = "{\"code\":\"" + code + "\",\"orderAmount\":100}";
        assertTrue(send(resident, post(API + "/coupons/validate"), order, 200).get("valid").asBoolean());
        assertFalse(send(outsider, post(API + "/coupons/validate"), order, 200).get("valid").asBoolean());
    }

    @Test
    void demandsAreRaisedAndSupportedByMembers() throws Exception {
        String request = "{\"title\":\"Swimming\",\"categoryId\":\"c\",\"createdByUserId\":1}";
        send(outsider, post(API + "/demands"), "{\"title\":\"S\",\"categoryId\":\"c\",\"communityId\":" + own + "}", 403);
        JsonNode demand = send(resident, post(API + "/demands"), request, 201);
        assertEquals(own, demand.get("communityId").asLong());
        String interest = API + "/demands/" + demand.get("id").asText() + "/interest";

        mvc.perform(as(outsider, post(interest))).andExpect(status().isForbidden());
        mvc.perform(as(neighbour, post(interest).param("residentUserId", "1")))
                .andExpect(jsonPath("$.interestedFamiliesCount").value(2));
        mvc.perform(as(outsider, get(API + "/demands"))).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(as(outsider, get(API + "/demands").param("communityId", "" + own))).andExpect(status().isForbidden());
    }

    @Test
    void marketEventsAreRunByTheirCommunitysManagers() throws Exception {
        String business = verifiedBusiness();
        String event = "{\"title\":\"Market\",\"eventDate\":\"" + LocalDate.now().plusDays(9) + "\",\"totalBooths\":2}";
        send(resident, post(API + "/market-events"), event, 403);
        JsonNode created = send(admin, post(API + "/market-events"), event, 201);
        assertEquals(own, created.get("communityId").asLong());
        String id = created.get("id").asText();
        mvc.perform(as(outsider, get(API + "/market-events/" + id))).andExpect(status().isForbidden());
        mvc.perform(as(outsider, get(API + "/market-events/" + id + "/booths"))).andExpect(status().isForbidden());

        String apply = "{\"marketEventId\":\"" + id + "\",\"businessId\":\"" + business + "\"}";
        send(neighbour, post(API + "/market-events/apply-booth"), apply, 403);
        send(owner, post(API + "/market-events/apply-booth"), apply, 201);

        String booth = json.readTree(mvc.perform(as(resident, get(API + "/market-events/" + id + "/booths")))
                .andReturn().getResponse().getContentAsString()).get(0).get("id").asText();
        for (String token : List.of(owner, outsider)) {
            mvc.perform(as(token, assign(booth, business))).andExpect(status().isForbidden());
        }
        mvc.perform(as(admin, assign(booth, business))).andExpect(status().isOk());
        mvc.perform(as(admin, assign(booth, business))).andExpect(status().isConflict());
    }

    private static MockHttpServletRequestBuilder assign(String booth, String business) {
        return post(API + "/market-events/assign-booth").param("boothId", booth).param("businessId", business);
    }

    /** A verified merchant run by {@link #owner}. */
    private String verifiedBusiness() throws Exception {
        String id = send(owner, post(API + "/businesses"), "{\"name\":\"Shop\",\"categoryId\":\"c\"}", 201).get("id").asText();
        send(owner, post(API + "/businesses/" + id + "/kyc"), KYC, 200);
        send(platform, post(API + "/admin/businesses/" + id + "/verify"), "{\"status\":\"VERIFIED\",\"commissionRatePct\":5}", 200);
        return id;
    }

    private String offer(String business) throws Exception {
        return send(owner, post(API + "/deals"), offerBody(business, ""), 201).get("id").asText();
    }

    private static String offerBody(String business, String extra) {
        return "{\"businessId\":\"" + business + "\",\"categoryId\":\"c\",\"title\":\"Deal\",\"dealType\":\"PERCENTAGE_OFF\""
                + ",\"regularPrice\":100,\"communityPrice\":80,\"validUntil\":\"" + LocalDate.now().plusDays(30) + "\"" + extra + "}";
    }

    /** {@code expected} is the exact status, or -4 for any client error. */
    private JsonNode send(String token, MockHttpServletRequestBuilder request, String body, int expected) throws Exception {
        return json.readTree(mvc.perform(as(token, body(request, body)))
                .andExpect(expected == -4 ? status().is4xxClientError() : status().is(expected))
                .andReturn().getResponse().getContentAsString());
    }

    private static MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + token);
    }

    private String token(String role, long communityId) {
        return tokens.generateToken(user(role, communityId));
    }

    private static AppUser user(String role, long communityId) {
        long id = IDS.incrementAndGet();
        return AppUser.builder().id(id).email("u" + id + "@x.test").fullName("Person " + id).role(role)
                .block("B").flatNo("7").community(Community.builder().id(communityId).build()).build();
    }
}
