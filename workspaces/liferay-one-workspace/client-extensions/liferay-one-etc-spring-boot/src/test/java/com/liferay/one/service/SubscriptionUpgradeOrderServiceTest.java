/**
 * SPDX-FileCopyrightText: (c) 2026 Liferay, Inc. https://liferay.com
 * SPDX-License-Identifier: LGPL-2.1-or-later OR LicenseRef-Liferay-DXP-EULA-2.0.0-2023-06
 */

package com.liferay.one.service;

import com.liferay.headless.admin.user.client.dto.v1_0.PostalAddress;
import com.liferay.headless.admin.user.client.dto.v1_0.UserAccount;
import com.liferay.headless.commerce.admin.catalog.client.dto.v1_0.Sku;
import com.liferay.headless.commerce.admin.channel.client.dto.v1_0.Channel;
import com.liferay.headless.commerce.admin.order.client.dto.v1_0.Order;
import com.liferay.headless.commerce.admin.order.client.dto.v1_0.OrderItem;
import com.liferay.one.constants.CommerceOrderConstants;
import com.liferay.one.exception.SubscriptionUpgradeException;
import com.liferay.one.model.Contract;
import com.liferay.one.model.Project;
import com.liferay.one.model.SubscriptionUpgrade;
import com.liferay.one.model.SubscriptionUpgradePrice;
import com.liferay.one.subscription.upgrade.SubscriptionUpgradeCheckerTestUtil;
import com.liferay.one.util.KeyedLock;
import com.liferay.portal.kernel.security.auth.PrincipalException;

import java.math.BigDecimal;

import java.time.Instant;

import java.util.List;
import java.util.Map;

import org.json.JSONObject;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;

import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

/**
 * @author Ricardo Mariz
 */
@DisplayName(
	"[SVC-SUBSCRIPTIONUPGRADEORDERSERVICE] SubscriptionUpgradeOrderService"
)
public class SubscriptionUpgradeOrderServiceTest {

	@BeforeEach
	public void setUp() throws Exception {
		ReflectionTestUtils.setField(
			_subscriptionUpgradeOrderService, "_commerceChannelService",
			_commerceChannelService);
		ReflectionTestUtils.setField(
			_subscriptionUpgradeOrderService,
			"_commerceChannelExternalReferenceCode", "CHANNEL");
		ReflectionTestUtils.setField(
			_subscriptionUpgradeOrderService, "_commerceOrderItemService",
			_commerceOrderItemService);
		ReflectionTestUtils.setField(
			_subscriptionUpgradeOrderService, "_commerceOrderService",
			_commerceOrderService);
		ReflectionTestUtils.setField(
			_subscriptionUpgradeOrderService, "_commerceSkuService",
			_commerceSkuService);
		ReflectionTestUtils.setField(
			_subscriptionUpgradeOrderService, "_contractService",
			_contractService);
		ReflectionTestUtils.setField(
			_subscriptionUpgradeOrderService, "_keyedLock", new KeyedLock());
		ReflectionTestUtils.setField(
			_subscriptionUpgradeOrderService, "_opportunityRetryMillis", 0L);
		ReflectionTestUtils.setField(
			_subscriptionUpgradeOrderService, "_postalAddressService",
			_postalAddressService);
		ReflectionTestUtils.setField(
			_subscriptionUpgradeOrderService, "_projectService",
			_projectService);
		ReflectionTestUtils.setField(
			_subscriptionUpgradeOrderService, "_provisioningIssueService",
			_provisioningIssueService);
		ReflectionTestUtils.setField(
			_subscriptionUpgradeOrderService, "_subscriptionUpgradeService",
			_subscriptionUpgradeService);

		Channel channel = new Channel();

		channel.setId(() -> 3L);

		Mockito.when(
			_commerceChannelService.fetchChannel("CHANNEL")
		).thenReturn(
			channel
		);

		Mockito.when(
			_commerceOrderService.addCart(
				9, _BILLING_ADDRESS_ID, 3, "USD", null, "CMP", _SKU_ID)
		).thenReturn(
			_ORDER_ID
		);

		Order order = new Order();

		order.setId(() -> _ORDER_ID);

		Mockito.when(
			_commerceOrderService.getCommerceOrder(_ORDER_ID)
		).thenReturn(
			order
		);

		OrderItem orderItem = new OrderItem();

		orderItem.setId(() -> _ORDER_ITEM_ID);

		Mockito.when(
			_commerceOrderItemService.getCommerceOrderItems(_ORDER_ID)
		).thenReturn(
			List.of(orderItem)
		);

		Sku sku = new Sku();

		sku.setId(() -> _SKU_ID);

		Mockito.when(
			_commerceSkuService.fetchSku("SKU_CMP")
		).thenReturn(
			sku
		);

		Contract contract = _createContract("CONTRACT");

		Mockito.when(
			_contractService.fetchContract(_CONTRACT_ID)
		).thenReturn(
			contract
		);

		PostalAddress postalAddress = new PostalAddress();

		postalAddress.setId(() -> _BILLING_ADDRESS_ID);

		Mockito.when(
			_postalAddressService.getAccountPostalAddresses("ACCOUNT")
		).thenReturn(
			List.of(postalAddress)
		);

		Mockito.when(
			_projectService.getProject(_PROJECT_EXTERNAL_REFERENCE_CODE)
		).thenReturn(
			new Project(
				new JSONObject(
				).put(
					"externalReferenceCode", _PROJECT_EXTERNAL_REFERENCE_CODE
				).put(
					"name", "Project"
				).put(
					"r_accountEntryToProject_accountEntryERC", "ACCOUNT"
				).put(
					"r_accountEntryToProject_accountEntryId", 9L
				))
		);

		Mockito.when(
			_subscriptionUpgradeService.getSubscriptionUpgradePrice(
				"liferay-platform-cmp", _PROJECT_EXTERNAL_REFERENCE_CODE,
				_userAccount)
		).thenReturn(
			new SubscriptionUpgradePrice(
				Instant.parse("2027-09-30T00:00:00Z"), null, "USD", null,
				"liferay-platform-cmp", 0, 7, new BigDecimal("58.33"),
				new BigDecimal("10000"), null, null, new BigDecimal("5833.33"))
		);

		Mockito.when(
			_subscriptionUpgradeService.getSubscriptionUpgrade(
				"liferay-platform-cmp", _PROJECT_EXTERNAL_REFERENCE_CODE,
				_userAccount)
		).thenReturn(
			_subscriptionUpgrade
		);

		_userAccount.setEmailAddress(() -> "buyer@liferay.com");
	}

	@Test
	public void testAddSubscriptionUpgradeOrder() throws Exception {
		Order order =
			_subscriptionUpgradeOrderService.addSubscriptionUpgradeOrder(
				_BILLING_ADDRESS_ID, null, "liferay-platform-cmp",
				_PROJECT_EXTERNAL_REFERENCE_CODE, _userAccount);

		Assertions.assertEquals(_ORDER_ID, order.getId());

		Mockito.verify(
			_commerceOrderService
		).addCart(
			9, _BILLING_ADDRESS_ID, 3, "USD", null, "CMP", _SKU_ID
		);

		ArgumentCaptor<OrderItem> orderItemArgumentCaptor =
			ArgumentCaptor.forClass(OrderItem.class);

		Mockito.verify(
			_commerceOrderItemService
		).patchOrderItem(
			ArgumentMatchers.eq(_ORDER_ITEM_ID),
			orderItemArgumentCaptor.capture()
		);

		OrderItem patchOrderItem = orderItemArgumentCaptor.getValue();

		Assertions.assertEquals(
			new BigDecimal("5833.33"), patchOrderItem.getFinalPrice());
		Assertions.assertTrue(patchOrderItem.getPriceManuallyAdjusted());
		Assertions.assertEquals(
			new BigDecimal("5833.33"), patchOrderItem.getUnitPrice());

		ArgumentCaptor<Order> orderArgumentCaptor = ArgumentCaptor.forClass(
			Order.class);

		Mockito.verify(
			_commerceOrderService, Mockito.times(2)
		).patchOrder(
			ArgumentMatchers.eq(_ORDER_ID), orderArgumentCaptor.capture()
		);

		List<Order> patchOrders = orderArgumentCaptor.getAllValues();

		Order pendingPatchOrder = patchOrders.get(0);

		Assertions.assertEquals(
			CommerceOrderConstants.ORDER_STATUS_PENDING,
			pendingPatchOrder.getOrderStatus());

		Order processingPatchOrder = patchOrders.get(1);

		Assertions.assertEquals(
			CommerceOrderConstants.ORDER_STATUS_PROCESSING,
			processingPatchOrder.getOrderStatus());
		Assertions.assertNull(processingPatchOrder.getPaymentStatus());
		Assertions.assertEquals(
			new BigDecimal("5833.33"), processingPatchOrder.getTotal());

		Map<String, Object> customFields =
			(Map<String, Object>)pendingPatchOrder.getCustomFields();

		Assertions.assertEquals(_CONTRACT_ID, customFields.get("contractId"));
		Assertions.assertEquals("Project", customFields.get("projectName"));
		Assertions.assertEquals(
			_PROJECT_EXTERNAL_REFERENCE_CODE,
			customFields.get("salesforceProjectId"));

		JSONObject orderMetadataJSONObject = new JSONObject(
			(String)customFields.get("order-metadata"));

		Assertions.assertEquals(
			"CONTRACT",
			orderMetadataJSONObject.getString("salesforceContractId"));
		Assertions.assertEquals(
			"2027-09-30",
			orderMetadataJSONObject.getString("subscriptionUpgradeEndDate"));
		Assertions.assertEquals(
			"liferay-platform-cmp",
			orderMetadataJSONObject.getString("subscriptionUpgradeKey"));
	}

	@Test
	public void testAddSubscriptionUpgradeOrderCancelsAnOrderThatCannotBecomeAnUpgrade()
		throws Exception {

		Mockito.doThrow(
			new IllegalStateException()
		).when(
			_commerceOrderService
		).patchOrder(
			ArgumentMatchers.eq(_ORDER_ID), ArgumentMatchers.any(Order.class)
		);

		Assertions.assertThrows(
			IllegalStateException.class,
			() -> _subscriptionUpgradeOrderService.addSubscriptionUpgradeOrder(
				_BILLING_ADDRESS_ID, null, "liferay-platform-cmp",
				_PROJECT_EXTERNAL_REFERENCE_CODE, _userAccount));

		Mockito.verify(
			_commerceOrderService
		).updateOrder(
			null, _ORDER_ID, CommerceOrderConstants.ORDER_STATUS_CANCELLED
		);

		Mockito.verify(
			_commerceOrderService, Mockito.never()
		).createSubscriptionUpgradeOpportunity(
			_ORDER_ID
		);
	}

	@Test
	public void testAddSubscriptionUpgradeOrderCreatesTheOpportunityOnce()
		throws Exception {

		_subscriptionUpgradeOrderService.addSubscriptionUpgradeOrder(
			_BILLING_ADDRESS_ID, null, "liferay-platform-cmp",
			_PROJECT_EXTERNAL_REFERENCE_CODE, _userAccount);

		Mockito.verify(
			_commerceOrderService
		).createSubscriptionUpgradeOpportunity(
			_ORDER_ID
		);

		Mockito.verifyNoInteractions(_provisioningIssueService);
	}

	@Test
	public void testAddSubscriptionUpgradeOrderDoesNotSendAgainAfterAnUnknownFailure()
		throws Exception {

		Mockito.doThrow(
			new RuntimeException()
		).when(
			_commerceOrderService
		).createSubscriptionUpgradeOpportunity(
			_ORDER_ID
		);

		_subscriptionUpgradeOrderService.addSubscriptionUpgradeOrder(
			_BILLING_ADDRESS_ID, null, "liferay-platform-cmp",
			_PROJECT_EXTERNAL_REFERENCE_CODE, _userAccount);

		Mockito.verify(
			_commerceOrderService
		).createSubscriptionUpgradeOpportunity(
			_ORDER_ID
		);

		Mockito.verify(
			_provisioningIssueService
		).addSubscriptionUpgradeOpportunityErrorIssue(
			ArgumentMatchers.any(RuntimeException.class),
			ArgumentMatchers.eq(_ORDER_ID),
			ArgumentMatchers.eq(_PROJECT_EXTERNAL_REFERENCE_CODE)
		);
	}

	@Test
	public void testAddSubscriptionUpgradeOrderKeepsTheOrderWhenSalesforceKeepsRefusing()
		throws Exception {

		IllegalStateException illegalStateException =
			new IllegalStateException();

		Mockito.doThrow(
			illegalStateException
		).when(
			_commerceOrderService
		).createSubscriptionUpgradeOpportunity(
			_ORDER_ID
		);

		Order order =
			_subscriptionUpgradeOrderService.addSubscriptionUpgradeOrder(
				_BILLING_ADDRESS_ID, null, "liferay-platform-cmp",
				_PROJECT_EXTERNAL_REFERENCE_CODE, _userAccount);

		Assertions.assertEquals(_ORDER_ID, order.getId());

		Mockito.verify(
			_commerceOrderService, Mockito.times(3)
		).createSubscriptionUpgradeOpportunity(
			_ORDER_ID
		);

		Mockito.verify(
			_provisioningIssueService
		).addSubscriptionUpgradeOpportunityErrorIssue(
			illegalStateException, _ORDER_ID, _PROJECT_EXTERNAL_REFERENCE_CODE
		);
	}

	@Test
	public void testAddSubscriptionUpgradeOrderLooksForAProcessingOrderOfTheAccount()
		throws Exception {

		_subscriptionUpgradeOrderService.addSubscriptionUpgradeOrder(
			_BILLING_ADDRESS_ID, null, "liferay-platform-cmp",
			_PROJECT_EXTERNAL_REFERENCE_CODE, _userAccount);

		ArgumentCaptor<String> argumentCaptor = ArgumentCaptor.forClass(
			String.class);

		Mockito.verify(
			_commerceOrderService
		).getOrders(
			argumentCaptor.capture()
		);

		Assertions.assertEquals(
			"accountId/any(x:x eq 9) and orderStatus/any(x:x eq 10) and " +
				"orderTypeExternalReferenceCode eq 'CMP'",
			argumentCaptor.getValue());
	}

	@Test
	public void testAddSubscriptionUpgradeOrderRefusesABillingAddressOfAnotherAccount()
		throws Exception {

		ResponseStatusException responseStatusException =
			Assertions.assertThrows(
				ResponseStatusException.class,
				() ->
					_subscriptionUpgradeOrderService.
						addSubscriptionUpgradeOrder(
							8, null, "liferay-platform-cmp",
							_PROJECT_EXTERNAL_REFERENCE_CODE, _userAccount));

		Assertions.assertEquals(
			HttpStatus.BAD_REQUEST, responseStatusException.getStatusCode());

		_verifyNoOrder();
	}

	@Test
	public void testAddSubscriptionUpgradeOrderRefusesAProjectWithAProcessingOrder()
		throws Exception {

		Order processingOrder = new Order();

		processingOrder.setCustomFields(
			() -> Map.of(
				"salesforceProjectId", _PROJECT_EXTERNAL_REFERENCE_CODE));

		Order otherProjectOrder = new Order();

		otherProjectOrder.setCustomFields(
			() -> Map.of("salesforceProjectId", "OTHER"));

		Mockito.when(
			_commerceOrderService.getOrders(ArgumentMatchers.anyString())
		).thenReturn(
			List.of(otherProjectOrder)
		);

		_subscriptionUpgradeOrderService.addSubscriptionUpgradeOrder(
			_BILLING_ADDRESS_ID, null, "liferay-platform-cmp",
			_PROJECT_EXTERNAL_REFERENCE_CODE, _userAccount);

		Mockito.when(
			_commerceOrderService.getOrders(ArgumentMatchers.anyString())
		).thenReturn(
			List.of(otherProjectOrder, processingOrder)
		);

		Assertions.assertThrows(
			SubscriptionUpgradeException.class,
			() -> _subscriptionUpgradeOrderService.addSubscriptionUpgradeOrder(
				_BILLING_ADDRESS_ID, null, "liferay-platform-cmp",
				_PROJECT_EXTERNAL_REFERENCE_CODE, _userAccount));

		Mockito.verify(
			_commerceOrderService
		).addCart(
			ArgumentMatchers.anyLong(), ArgumentMatchers.anyLong(),
			ArgumentMatchers.anyLong(), ArgumentMatchers.anyString(),
			ArgumentMatchers.isNull(), ArgumentMatchers.anyString(),
			ArgumentMatchers.anyLong()
		);
	}

	@Test
	public void testAddSubscriptionUpgradeOrderRefusesAProjectWithoutTheContract()
		throws Exception {

		Mockito.when(
			_contractService.fetchContract(_CONTRACT_ID)
		).thenReturn(
			null
		);

		Assertions.assertThrows(
			SubscriptionUpgradeException.class,
			() -> _subscriptionUpgradeOrderService.addSubscriptionUpgradeOrder(
				_BILLING_ADDRESS_ID, null, "liferay-platform-cmp",
				_PROJECT_EXTERNAL_REFERENCE_CODE, _userAccount));

		_verifyNoOrder();
	}

	@Test
	public void testAddSubscriptionUpgradeOrderRefusesAUserWithoutRole()
		throws Exception {

		Mockito.when(
			_subscriptionUpgradeService.getSubscriptionUpgrade(
				"liferay-platform-cmp", _PROJECT_EXTERNAL_REFERENCE_CODE,
				_userAccount)
		).thenThrow(
			new PrincipalException()
		);

		Assertions.assertThrows(
			PrincipalException.class,
			() -> _subscriptionUpgradeOrderService.addSubscriptionUpgradeOrder(
				_BILLING_ADDRESS_ID, null, "liferay-platform-cmp",
				_PROJECT_EXTERNAL_REFERENCE_CODE, _userAccount));

		_verifyNoOrder();
	}

	@Test
	public void testAddSubscriptionUpgradeOrderSendsAgainAfterSalesforceRefuses()
		throws Exception {

		Mockito.doThrow(
			new IllegalStateException()
		).doNothing(
		).when(
			_commerceOrderService
		).createSubscriptionUpgradeOpportunity(
			_ORDER_ID
		);

		_subscriptionUpgradeOrderService.addSubscriptionUpgradeOrder(
			_BILLING_ADDRESS_ID, null, "liferay-platform-cmp",
			_PROJECT_EXTERNAL_REFERENCE_CODE, _userAccount);

		Mockito.verify(
			_commerceOrderService, Mockito.times(2)
		).createSubscriptionUpgradeOpportunity(
			_ORDER_ID
		);

		Mockito.verifyNoInteractions(_provisioningIssueService);
	}

	private Contract _createContract(String externalReferenceCode) {
		Contract contract = Mockito.mock(Contract.class);

		Mockito.when(
			contract.getExternalReferenceCode()
		).thenReturn(
			externalReferenceCode
		);

		Mockito.when(
			contract.getId()
		).thenReturn(
			_CONTRACT_ID
		);

		return contract;
	}

	private void _verifyNoOrder() throws Exception {
		Mockito.verify(
			_commerceOrderService, Mockito.never()
		).addCart(
			ArgumentMatchers.anyLong(), ArgumentMatchers.anyLong(),
			ArgumentMatchers.anyLong(), ArgumentMatchers.anyString(),
			ArgumentMatchers.isNull(), ArgumentMatchers.anyString(),
			ArgumentMatchers.anyLong()
		);
	}

	private static final long _BILLING_ADDRESS_ID = 7;

	private static final long _CONTRACT_ID = 8;

	private static final long _ORDER_ID = 55;

	private static final long _ORDER_ITEM_ID = 56;

	private static final String _PROJECT_EXTERNAL_REFERENCE_CODE = "PROJECT";

	private static final long _SKU_ID = 57;

	private final CommerceChannelService _commerceChannelService = Mockito.mock(
		CommerceChannelService.class);
	private final CommerceOrderItemService _commerceOrderItemService =
		Mockito.mock(CommerceOrderItemService.class);
	private final CommerceOrderService _commerceOrderService = Mockito.mock(
		CommerceOrderService.class);
	private final CommerceSkuService _commerceSkuService = Mockito.mock(
		CommerceSkuService.class);
	private final ContractService _contractService = Mockito.mock(
		ContractService.class);
	private final PostalAddressService _postalAddressService = Mockito.mock(
		PostalAddressService.class);
	private final ProjectService _projectService = Mockito.mock(
		ProjectService.class);
	private final ProvisioningIssueService _provisioningIssueService =
		Mockito.mock(ProvisioningIssueService.class);
	private final SubscriptionUpgrade _subscriptionUpgrade =
		new SubscriptionUpgrade(
			SubscriptionUpgradeCheckerTestUtil.createEntitlement(
				_CONTRACT_ID, 1, "SKU_PLATFORM"),
			Instant.parse("2027-09-30T00:00:00Z"), "SKU_PLATFORM",
			"liferay-platform-cmp", "CMP", 100, "SKU_CMP", "cmp");
	private final SubscriptionUpgradeOrderService
		_subscriptionUpgradeOrderService =
			new SubscriptionUpgradeOrderService();
	private final SubscriptionUpgradeService _subscriptionUpgradeService =
		Mockito.mock(SubscriptionUpgradeService.class);
	private final UserAccount _userAccount = new UserAccount();

}