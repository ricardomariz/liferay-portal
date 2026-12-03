/**
 * SPDX-FileCopyrightText: (c) 2000 Liferay, Inc. https://liferay.com
 * SPDX-License-Identifier: LGPL-2.1-or-later OR LicenseRef-Liferay-DXP-EULA-2.0.0-2023-06
 */

import Loading from '~/components/Loading/Loading';
import CostBreakdown from '~/pages/ProductPurchase/SubscriptionUpgrade/components/CostBreakdown/CostBreakdown';
import {useSubscriptionUpgradeLayoutContext} from '~/pages/ProductPurchase/SubscriptionUpgrade/components/SubscriptionUpgradeLayout/SubscriptionUpgradeLayout';
import SubscriptionUpgradeSummary from '~/pages/ProductPurchase/SubscriptionUpgrade/components/SubscriptionUpgradeSummary/SubscriptionUpgradeSummary';
import useSubscriptionUpgradePricing from '~/pages/ProductPurchase/SubscriptionUpgrade/hooks/useSubscriptionUpgradePricing';
import Projects from '~/services/spring-boot/Projects';

const CMPAddOnSummary = () => {
	const {projectExternalReferenceCode, subscriptionUpgrade} =
		useSubscriptionUpgradeLayoutContext();

	const {data: pricing, isLoading} = useSubscriptionUpgradePricing(
		projectExternalReferenceCode,
		subscriptionUpgrade.key
	);

	if (isLoading) {
		return <Loading.Page />;
	}

	return (
		<SubscriptionUpgradeSummary
			disabled={!pricing}
			onConfirm={(billingAddress) =>
				Projects.postSubscriptionUpgradeOrder(
					projectExternalReferenceCode,
					subscriptionUpgrade.key,
					billingAddress.id!
				)
			}
		>
			{pricing && (
				<CostBreakdown
					lineItems={[
						{
							name: subscriptionUpgrade.targetProduct,
							quantity: 1,
							total: pricing.total,
							unitPrice:
								pricing.targetAnnualPrice ?? pricing.total,
						},
					]}
					pricing={pricing}
				/>
			)}
		</SubscriptionUpgradeSummary>
	);
};

export default CMPAddOnSummary;
