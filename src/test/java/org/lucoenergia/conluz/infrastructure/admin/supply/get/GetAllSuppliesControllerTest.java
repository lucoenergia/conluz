package org.lucoenergia.conluz.infrastructure.admin.supply.get;

import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.domain.admin.supply.Supply;
import org.lucoenergia.conluz.domain.admin.supply.SupplyMother;
import org.lucoenergia.conluz.domain.admin.supply.create.CreateSupplyRepository;
import org.lucoenergia.conluz.domain.admin.community.Community;
import org.lucoenergia.conluz.domain.admin.community.CommunityMother;
import org.lucoenergia.conluz.domain.admin.community.create.CreateCommunityRepository;
import org.lucoenergia.conluz.domain.admin.user.User;
import org.lucoenergia.conluz.domain.admin.user.UserMother;
import org.lucoenergia.conluz.domain.admin.user.create.CreateUserRepository;
import org.lucoenergia.conluz.domain.shared.UserId;
import org.lucoenergia.conluz.infrastructure.shared.BaseControllerTest;
import org.lucoenergia.conluz.infrastructure.shared.security.auth.JwtAuthenticationFilter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.lucoenergia.conluz.domain.admin.community.CommunityMother.DEFAULT_COMMUNITY_ID;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class GetAllSuppliesControllerTest extends BaseControllerTest {

    private static final String URL = "/api/v1/communities/" + DEFAULT_COMMUNITY_ID + "/supplies";

    @Autowired
    private CreateUserRepository createUserRepository;
    @Autowired
    private CreateSupplyRepository createSupplyRepository;
    @Autowired
    private CreateCommunityRepository createCommunityRepository;

    @Test
    void testWithDefaultPagination() throws Exception {

        // Create two users
        User userOne = UserMother.randomUser();
        createUserRepository.create(userOne);
        User userTwo = UserMother.randomUser();
        createUserRepository.create(userTwo);

        // Create three supplies
        Supply supplyOne = SupplyMother.random(userOne).build();
        createSupplyRepository.create(supplyOne, UserId.of(userOne.getId()), DEFAULT_COMMUNITY_ID);
        Supply supplyTwo = SupplyMother.random(userOne).build();
        createSupplyRepository.create(supplyTwo, UserId.of(userOne.getId()), DEFAULT_COMMUNITY_ID);
        Supply supplyThree = SupplyMother.random(userTwo).build();
        createSupplyRepository.create(supplyThree, UserId.of(userTwo.getId()), DEFAULT_COMMUNITY_ID);

        String authHeader = loginAsCommunityAdmin(DEFAULT_COMMUNITY_ID);

        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, authHeader))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value("20"))
                .andExpect(jsonPath("$.totalElements").value("3"))
                .andExpect(jsonPath("$.totalPages").value("1"))
                .andExpect(jsonPath("$.number").value("0"))
                .andExpect(jsonPath("$.items.size()").value(3));
    }

    @Test
    void testEverySupplyInThePageReportsTheOwningCommunity() throws Exception {

        Community community = createCommunityRepository.create(CommunityMother.random().build());
        User user = createUserRepository.create(UserMother.randomUser());

        createSupplyRepository.create(SupplyMother.random(user).build(), UserId.of(user.getId()),
                community.getId());
        createSupplyRepository.create(SupplyMother.random(user).build(), UserId.of(user.getId()),
                community.getId());

        String authHeader = loginAsCommunityAdmin(community.getId());

        mockMvc.perform(get("/api/v1/communities/" + community.getId() + "/supplies")
                        .header(HttpHeaders.AUTHORIZATION, authHeader))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.size()").value(2))
                .andExpect(jsonPath("$.items[0].community.id").value(community.getId().toString()))
                .andExpect(jsonPath("$.items[0].community.name").value(community.getName()))
                .andExpect(jsonPath("$.items[1].community.id").value(community.getId().toString()))
                .andExpect(jsonPath("$.items[1].community.name").value(community.getName()));
    }

    @Test
    void testWithCustomPagination() throws Exception {

        // Create two users
        User userOne = UserMother.randomUser();
        createUserRepository.create(userOne);
        User userTwo = UserMother.randomUser();
        createUserRepository.create(userTwo);

        // Create three supplies
        Supply supplyOne = SupplyMother.random(userOne).build();
        createSupplyRepository.create(supplyOne, UserId.of(userOne.getId()), DEFAULT_COMMUNITY_ID);
        Supply supplyTwo = SupplyMother.random(userOne).build();
        createSupplyRepository.create(supplyTwo, UserId.of(userOne.getId()), DEFAULT_COMMUNITY_ID);
        Supply supplyThree = SupplyMother.random(userTwo).build();
        createSupplyRepository.create(supplyThree, UserId.of(userTwo.getId()), DEFAULT_COMMUNITY_ID);

        String authHeader = loginAsCommunityAdmin(DEFAULT_COMMUNITY_ID);

        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, authHeader)
                        .param("page", "1")
                        .param("size", "1"))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value("1"))
                .andExpect(jsonPath("$.totalElements").value("3"))
                .andExpect(jsonPath("$.totalPages").value("3"))
                .andExpect(jsonPath("$.number").value("1"))
                .andExpect(jsonPath("$.items.size()").value(1));
    }

    @Test
    void testWithUnknownParameter() throws Exception {

        // Create two users
        User userOne = UserMother.randomUser();
        createUserRepository.create(userOne);
        User userTwo = UserMother.randomUser();
        createUserRepository.create(userTwo);

        // Create three supplies
        Supply supplyOne = SupplyMother.random(userOne).build();
        supplyOne = createSupplyRepository.create(supplyOne, UserId.of(userOne.getId()), DEFAULT_COMMUNITY_ID);
        Supply supplyTwo = SupplyMother.random(userOne).build();
        supplyTwo = createSupplyRepository.create(supplyTwo, UserId.of(userOne.getId()), DEFAULT_COMMUNITY_ID);
        Supply supplyThree = SupplyMother.random(userTwo).build();
        supplyThree = createSupplyRepository.create(supplyThree, UserId.of(userTwo.getId()), DEFAULT_COMMUNITY_ID);

        String authHeader = loginAsCommunityAdmin(DEFAULT_COMMUNITY_ID);

        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, authHeader)
                        .queryParam("unkwnon", "foo"))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value("20"))
                .andExpect(jsonPath("$.totalElements").value("3"))
                .andExpect(jsonPath("$.totalPages").value("1"))
                .andExpect(jsonPath("$.number").value("0"))
                .andExpect(jsonPath("$.items.size()").value(3))
                // No sort is requested, so the listing's order is not defined: the supplies are found by id
                .andExpect(jsonPath("$.items[*].id").value(containsInAnyOrder(supplyOne.getId().toString(),
                        supplyTwo.getId().toString(), supplyThree.getId().toString())));
    }

    @Test
    void testWithWrongContentType() throws Exception {

        String authHeader = loginAsCommunityAdmin(DEFAULT_COMMUNITY_ID);

        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, authHeader)
                        .contentType(MediaType.TEXT_PLAIN))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value("20"))
                .andExpect(jsonPath("$.totalElements").value("0"))
                .andExpect(jsonPath("$.totalPages").value("0"))
                .andExpect(jsonPath("$.number").value("0"));
    }

    @Test
    void testPlatformAdminNotMemberIsForbidden() throws Exception {

        String authHeader = loginAsDefaultPlatformAdmin();

        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, authHeader))
                .andDo(print())
                .andExpect(status().isForbidden());
    }

    @Test
    void testNonMemberIsToldTheCommunityIsMissing() throws Exception {
        // A caller who is not a platform admin and holds no membership cannot see the community at
        // all, so listing its supplies is a 404 -- not the 403 a non-member platform admin gets.
        String authHeader = loginAsPartner();

        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, authHeader))
                .andDo(print())
                .andExpect(status().isNotFound());
    }

    @Test
    void testWithCustomSortingByUnknownField() throws Exception {

        // Create two users
        User userOne = UserMother.randomUser();
        createUserRepository.create(userOne);
        User userTwo = UserMother.randomUser();
        createUserRepository.create(userTwo);

        // Create three supplies
        Supply supplyOne = SupplyMother.random(userOne).build();
        createSupplyRepository.create(supplyOne, UserId.of(userOne.getId()), DEFAULT_COMMUNITY_ID);
        Supply supplyTwo = SupplyMother.random(userOne).build();
        createSupplyRepository.create(supplyTwo, UserId.of(userOne.getId()), DEFAULT_COMMUNITY_ID);
        Supply supplyThree = SupplyMother.random(userTwo).build();
        createSupplyRepository.create(supplyThree, UserId.of(userTwo.getId()), DEFAULT_COMMUNITY_ID);

        String authHeader = loginAsCommunityAdmin(DEFAULT_COMMUNITY_ID);

        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, authHeader)
                        .queryParam("sort", "unknown,asc"))
                .andDo(print())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.status").value(HttpStatus.BAD_REQUEST.value()))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void testWithCustomSortingByUnknownDirection() throws Exception {

        // Create two users
        User userOne = UserMother.randomUser();
        createUserRepository.create(userOne);
        User userTwo = UserMother.randomUser();
        createUserRepository.create(userTwo);

        // Create three supplies
        Supply supplyOne = SupplyMother.random(userOne).build();
        createSupplyRepository.create(supplyOne, UserId.of(userOne.getId()), DEFAULT_COMMUNITY_ID);
        Supply supplyTwo = SupplyMother.random(userOne).build();
        createSupplyRepository.create(supplyTwo, UserId.of(userOne.getId()), DEFAULT_COMMUNITY_ID);
        Supply supplyThree = SupplyMother.random(userTwo).build();
        createSupplyRepository.create(supplyThree, UserId.of(userTwo.getId()), DEFAULT_COMMUNITY_ID);

        String authHeader = loginAsCommunityAdmin(DEFAULT_COMMUNITY_ID);

        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, authHeader)
                        .queryParam("sort", "name,unknown"))
                .andDo(print())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.status").value(HttpStatus.BAD_REQUEST.value()))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void testWithCustomSorting() throws Exception {

        // Create two users
        User userOne = UserMother.randomUser();
        createUserRepository.create(userOne);
        User userTwo = UserMother.randomUser();
        createUserRepository.create(userTwo);

        // Create three supplies
        Supply supplyOne = SupplyMother.random(userOne).withName("First").build();
        supplyOne = createSupplyRepository.create(supplyOne, UserId.of(userOne.getId()), DEFAULT_COMMUNITY_ID);
        Supply supplyTwo = SupplyMother.random(userOne).withName("Second").build();
        supplyTwo = createSupplyRepository.create(supplyTwo, UserId.of(userOne.getId()), DEFAULT_COMMUNITY_ID);
        Supply supplyThree = SupplyMother.random(userTwo).withName("Third").build();
        supplyThree = createSupplyRepository.create(supplyThree, UserId.of(userTwo.getId()), DEFAULT_COMMUNITY_ID);

        String authHeader = loginAsCommunityAdmin(DEFAULT_COMMUNITY_ID);

        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, authHeader)
                        .queryParam("sort", "name,asc"))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value("20"))
                .andExpect(jsonPath("$.totalElements").value("3"))
                .andExpect(jsonPath("$.totalPages").value("1"))
                .andExpect(jsonPath("$.number").value("0"))
                .andExpect(jsonPath("$.items.size()").value(3))
                .andExpect(jsonPath("$.items[0].id").value(supplyOne.getId().toString()))
                .andExpect(jsonPath("$.items[1].id").value(supplyTwo.getId().toString()))
                .andExpect(jsonPath("$.items[2].id").value(supplyThree.getId().toString()));
    }

    @Test
    void testWithCustomSortingByMultipleFields() throws Exception {

        // Create two users
        User userOne = UserMother.randomUser();
        createUserRepository.create(userOne);
        User userTwo = UserMother.randomUser();
        createUserRepository.create(userTwo);

        // Create three supplies
        Supply supplyOne = SupplyMother.random(userOne).withName("First").withCode("B").build();
        supplyOne = createSupplyRepository.create(supplyOne, UserId.of(userOne.getId()), DEFAULT_COMMUNITY_ID);
        Supply supplyTwo = SupplyMother.random(userOne).withName("First").withCode("A").build();
        supplyTwo = createSupplyRepository.create(supplyTwo, UserId.of(userOne.getId()), DEFAULT_COMMUNITY_ID);
        Supply supplyThree = SupplyMother.random(userTwo).withName("Third").withCode("C").build();
        supplyThree = createSupplyRepository.create(supplyThree, UserId.of(userTwo.getId()), DEFAULT_COMMUNITY_ID);

        String authHeader = loginAsCommunityAdmin(DEFAULT_COMMUNITY_ID);

        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, authHeader)
                        .queryParam("sort", "name,asc")
                        .queryParam("sort", "code,asc"))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value("20"))
                .andExpect(jsonPath("$.totalElements").value("3"))
                .andExpect(jsonPath("$.totalPages").value("1"))
                .andExpect(jsonPath("$.number").value("0"))
                .andExpect(jsonPath("$.items.size()").value(3))
                .andExpect(jsonPath("$.items[0].id").value(supplyTwo.getId().toString()))
                .andExpect(jsonPath("$.items[1].id").value(supplyOne.getId().toString()))
                .andExpect(jsonPath("$.items[2].id").value(supplyThree.getId().toString()));
    }

    @Test
    void testWithCustomSortingAndCustomPagination() throws Exception {

        // Create two users
        User userOne = UserMother.randomUser();
        createUserRepository.create(userOne);
        User userTwo = UserMother.randomUser();
        createUserRepository.create(userTwo);

        // Create three supplies
        Supply supplyOne = SupplyMother.random(userOne).withName("First").build();
        supplyOne = createSupplyRepository.create(supplyOne, UserId.of(userOne.getId()), DEFAULT_COMMUNITY_ID);
        Supply supplyTwo = SupplyMother.random(userOne).withName("Second").build();
        supplyTwo = createSupplyRepository.create(supplyTwo, UserId.of(userOne.getId()), DEFAULT_COMMUNITY_ID);
        Supply supplyThree = SupplyMother.random(userTwo).withName("Third").build();
        supplyThree = createSupplyRepository.create(supplyThree, UserId.of(userTwo.getId()), DEFAULT_COMMUNITY_ID);

        String authHeader = loginAsCommunityAdmin(DEFAULT_COMMUNITY_ID);

        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, authHeader)
                        .queryParam("sort", "name,desc")
                        .queryParam("page", "1")
                        .queryParam("size", "1"))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value("1"))
                .andExpect(jsonPath("$.totalElements").value("3"))
                .andExpect(jsonPath("$.totalPages").value("3"))
                .andExpect(jsonPath("$.number").value("1"))
                .andExpect(jsonPath("$.items.size()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(supplyTwo.getId().toString()));
    }

    @Test
    void testWithMissingToken() throws Exception {

        mockMvc.perform(get(URL))
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.status").value(HttpStatus.UNAUTHORIZED.value()))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void testWithWrongToken() throws Exception {

        final String wrongToken = JwtAuthenticationFilter.AUTHORIZATION_HEADER_PREFIX +
                "wrong";

        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, wrongToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.status").value(HttpStatus.UNAUTHORIZED.value()))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void testWithExpiredToken() throws Exception {

        final String expiredToken = JwtAuthenticationFilter.AUTHORIZATION_HEADER_PREFIX +
                "eyJhbGciOiJIUzI1NiJ9.eyJyb2xlIjoiQURNSU4iLCJzdWIiOiJiMTFlMTgxNS1mNzE0LTRmNGEtOGZjMS0yNjQxM2FmM2YzYmIiLCJpYXQiOjE3MDQyNzkzNzIsImV4cCI6MTcwNDI4MTE3Mn0.xvJF4LjS7oIcMUXjI7WbHkuxTnmuJn-3JVcwWm6qbok";

        mockMvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, expiredToken))
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.status").value(HttpStatus.UNAUTHORIZED.value()))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }
}
