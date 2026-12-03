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
import com.liferay.one.constants.ProductSpecificationConstants;
import com.liferay.one.exception.SubscriptionUpgradeException;
import com.liferay.one.model.Contract;
import com.liferay.one.model.Entitlement;
import com.liferay.one.model.Project;
import com.liferay.one.model.SubscriptionUpgrade;
import com.liferay.one.model.SubscriptionUpgradePrice;
import com.liferay.one.util.KeyedLock;
import com.liferay.petra.string.StringBundler;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

import org.json.JSONObject;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * @author Ricardo Mariz
 */
@Component
public class SubscriptionUpgradeOrderService {

	/**
	 * Creates the order of an upgrade that a project buys in the middle of its
	 * contract. The order is left Processing, with no payment, until Salesforce
	 * closes the opportunity, and a project holds one such order per upgrade
	 * at a time.
	 */
	public Order addSubscriptionUpgradeOrder(
			long billingAddressId, Jwt jwt, String key,
			String projectExternalReferenceCode, UserAccount userAccount)
		throws Exception {

		SubscriptionUpgrade subscriptionUpgrade =
			_subscriptionUpgradeService.getSubscriptionUpgrade(
				key, projectExternalReferenceCode, userAccount);

		String orderTypeExternalReferenceCode =
			_orderTypeExternalReferenceCodes.get(subscriptionUpgrade.getType());

		if (orderTypeExternalReferenceCode == null) {
			throw new SubscriptionUpgradeException(
				"No order type exists for the upgrade " + key);
		}

		Project project = _projectService.getProject(
			projectExternalReferenceCode);

		if (!_hasPostalAddress(
				project.getAccountExternalReferenceCode(), billingAddressId)) {

			throw new ResponseStatusException(
				HttpStatus.BAD_REQUEST,
				StringBundler.concat(
					"Billing address ", billingAddressId,
					" does not belong to the account of project ",
					projectExternalReferenceCode));
		}

		return _keyedLock.withLock(
			StringBundler.concat(
				_LOCK_KEY_PREFIX, projectExternalReferenceCode, "#", key),
			() -> _addSubscriptionUpgradeOrder(
				billingAddressId, jwt, orderTypeExternalReferenceCode, project,
				subscriptionUpgrade, userAccount));
	}

	private Order _addSubscriptionUpgradeOrder(
			long billingAddressId, Jwt jwt,
			String orderTypeExternalReferenceCode, Project project,
			SubscriptionUpgrade subscriptionUpgrade, UserAccount userAccount)
		throws Exception {

		if (_hasProcessingOrder(orderTypeExternalReferenceCode, project)) {
			throw new SubscriptionUpgradeException(
				StringBundler.concat(
					"Project ", project.getExternalReferenceCode(),
					" already has an order for the upgrade ",
					subscriptionUpgrade.getKey()));
		}

		Contract contract = _fetchContract(subscriptionUpgrade);

		if (contract == null) {
			throw new SubscriptionUpgradeException(
				StringBundler.concat(
					"Project ", project.getExternalReferenceCode(),
					" has no contract for the upgrade ",
					subscriptionUpgrade.getKey()));
		}

		SubscriptionUpgradePrice subscriptionUpgradePrice =
			_subscriptionUpgradeService.getSubscriptionUpgradePrice(
				subscriptionUpgrade.getKey(),
				project.getExternalReferenceCode(), userAccount);

		Channel channel = _commerceChannelService.fetchChannel(
			_commerceChannelExternalReferenceCode);
		Sku sku = _commerceSkuService.fetchSku(
			subscriptionUpgrade.getTargetSkuExternalReferenceCode());

		long orderId = _commerceOrderService.addCart(
			project.getAccountId(), billingAddressId, channel.getId(),
			subscriptionUpgradePrice.getCurrencyCode(), jwt,
			orderTypeExternalReferenceCode, sku.getId());

		try {
			_updateSubscriptionUpgradeOrder(
				contract, orderId, project, subscriptionUpgrade,
				subscriptionUpgradePrice);
		}
		catch (Exception exception1) {
			try {
				_commerceOrderService.updateOrder(
					null, orderId,
					CommerceOrderConstants.ORDER_STATUS_CANCELLED);
			}
			catch (Exception exception2) {
				_log.error(
					"Unable to cancel subscription upgrade order " + orderId,
					exception2);
			}

			throw exception1;
		}

		_createSubscriptionUpgradeOpportunity(orderId, project);

		return _commerceOrderService.getCommerceOrder(orderId);
	}

	/**
	 * Sends the order to Salesforce. Only a refused request is sent again,
	 * because any other failure may have left an opportunity behind, and a
	 * second request would create another one. The order is kept when every
	 * attempt fails, and the team is told through a Jira issue.
	 */
	private void _createSubscriptionUpgradeOpportunity(
		long orderId, Project project) {

		for (int i = 1; i <= _OPPORTUNITY_MAX_ATTEMPTS; i++) {
			try {
				_commerceOrderService.createSubscriptionUpgradeOpportunity(
					orderId);

				return;
			}
			catch (Exception exception) {
				_log.error(
					StringBundler.concat(
						"Unable to create the Salesforce opportunity of ",
						"subscription upgrade order ", orderId, " on attempt ",
						i),
					exception);

				if ((exception instanceof IllegalStateException) &&
					(i < _OPPORTUNITY_MAX_ATTEMPTS)) {

					try {
						Thread.sleep(_opportunityRetryMillis * i);

						continue;
					}
					catch (InterruptedException interruptedException) {
						if (_log.isDebugEnabled()) {
							_log.debug(interruptedException);
						}

						Thread thread = Thread.currentThread();

						thread.interrupt();
					}
				}

				_provisioningIssueService.
					addSubscriptionUpgradeOpportunityErrorIssue(
						exception, orderId, project.getExternalReferenceCode());

				return;
			}
		}
	}

	private Contract _fetchContract(SubscriptionUpgrade subscriptionUpgrade)
		throws Exception {

		Entitlement baseEntitlement = subscriptionUpgrade.getBaseEntitlement();

		if ((baseEntitlement == null) ||
			(baseEntitlement.getContractId() <= 0)) {

			return null;
		}

		return _contractService.fetchContract(baseEntitlement.getContractId());
	}

	private boolean _hasPostalAddress(
			String accountExternalReferenceCode, long postalAddressId)
		throws Exception {

		for (PostalAddress postalAddress :
				_postalAddressService.getAccountPostalAddresses(
					accountExternalReferenceCode)) {

			if (Objects.equals(postalAddress.getId(), postalAddressId)) {
				return true;
			}
		}

		return false;
	}

	private boolean _hasProcessingOrder(
			String orderTypeExternalReferenceCode, Project project)
		throws Exception {

		for (Order order :
				_commerceOrderService.getOrders(
					StringBundler.concat(
						"accountId/any(x:x eq ", project.getAccountId(),
						") and orderStatus/any(x:x eq ",
						CommerceOrderConstants.ORDER_STATUS_PROCESSING,
						") and orderTypeExternalReferenceCode eq '",
						orderTypeExternalReferenceCode, "'"))) {

			Map<String, String> customFields =
				(Map<String, String>)order.getCustomFields();

			if ((customFields != null) &&
				Objects.equals(
					customFields.get("salesforceProjectId"),
					project.getExternalReferenceCode())) {

				return true;
			}
		}

		return false;
	}

	/**
	 * Turns the cart that the user created into an upgrade order. The price
	 * and the status are written by the service account, because a buyer
	 * cannot set them. Commerce moves an open order to Processing only through
	 * Pending, so the first write marks the order as an upgrade and makes it
	 * Pending, and the second makes it Processing.
	 */
	private void _updateSubscriptionUpgradeOrder(
			Contract contract, long orderId, Project project,
			SubscriptionUpgrade subscriptionUpgrade,
			SubscriptionUpgradePrice subscriptionUpgradePrice)
		throws Exception {

		for (OrderItem orderItem :
				_commerceOrderItemService.getCommerceOrderItems(orderId)) {

			OrderItem patchOrderItem = new OrderItem();

			patchOrderItem.setFinalPrice(subscriptionUpgradePrice::getTotal);
			patchOrderItem.setPriceManuallyAdjusted(() -> true);
			patchOrderItem.setUnitPrice(subscriptionUpgradePrice::getTotal);

			_commerceOrderItemService.patchOrderItem(
				orderItem.getId(), patchOrderItem);
		}

		Order patchOrder = new Order();

		Map<String, Object> customFields = new HashMap<>();

		customFields.put("contractId", contract.getId());
		customFields.put(
			"order-metadata",
			new JSONObject(
			).put(
				"salesforceContractId", contract.getExternalReferenceCode()
			).put(
				"salesforceProjectId", project.getExternalReferenceCode()
			).put(
				"subscriptionUpgradeEndDate",
				_dateTimeFormatter.format(
					subscriptionUpgrade.getContractEndDateInstant())
			).put(
				"subscriptionUpgradeKey", subscriptionUpgrade.getKey()
			).toString());
		customFields.put("projectName", project.getName());
		customFields.put(
			"salesforceProjectId", project.getExternalReferenceCode());

		patchOrder.setCustomFields(() -> customFields);

		patchOrder.setOrderStatus(
			() -> CommerceOrderConstants.ORDER_STATUS_PENDING);

		_commerceOrderService.patchOrder(orderId, patchOrder);

		patchOrder = new Order();

		patchOrder.setOrderStatus(
			() -> CommerceOrderConstants.ORDER_STATUS_PROCESSING);
		patchOrder.setTotal(subscriptionUpgradePrice::getTotal);

		_commerceOrderService.patchOrder(orderId, patchOrder);
	}

	private static final String _LOCK_KEY_PREFIX =
		"subscription-upgrade-order#";

	private static final int _OPPORTUNITY_MAX_ATTEMPTS = 3;

	private static final Log _log = LogFactory.getLog(
		SubscriptionUpgradeOrderService.class);

	private static final DateTimeFormatter _dateTimeFormatter =
		DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneOffset.UTC);
	private static final Map<String, String> _orderTypeExternalReferenceCodes =
		Map.of(
			ProductSpecificationConstants.SOLUTION_TYPE_AI_HUB, "AI_HUB",
			ProductSpecificationConstants.SOLUTION_TYPE_CMP,
			CommerceOrderConstants.ORDER_TYPE_EXTERNAL_REFERENCE_CODE_CMP);

	@Value("${liferay.one.commerce.channel.external.reference.code}")
	private String _commerceChannelExternalReferenceCode;

	@Autowired
	private CommerceChannelService _commerceChannelService;

	@Autowired
	private CommerceOrderItemService _commerceOrderItemService;

	@Autowired
	private CommerceOrderService _commerceOrderService;

	@Autowired
	private CommerceSkuService _commerceSkuService;

	@Autowired
	private ContractService _contractService;

	@Autowired
	private KeyedLock _keyedLock;

	@Value("${liferay.one.subscription.upgrade.opportunity.retry.millis:1000}")
	private long _opportunityRetryMillis;

	@Autowired
	private PostalAddressService _postalAddressService;

	@Autowired
	private ProjectService _projectService;

	@Autowired
	private ProvisioningIssueService _provisioningIssueService;

	@Autowired
	private SubscriptionUpgradeService _subscriptionUpgradeService;

}