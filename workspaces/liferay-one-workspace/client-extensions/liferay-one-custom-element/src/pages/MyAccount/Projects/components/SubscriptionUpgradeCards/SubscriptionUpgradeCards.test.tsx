/**
 * SPDX-FileCopyrightText: (c) 2000 Liferay, Inc. https://liferay.com
 * SPDX-License-Identifier: LGPL-2.1-or-later OR LicenseRef-Liferay-DXP-EULA-2.0.0-2023-06
 */

import {render, screen} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {useProject} from '~/context/ProjectContext';
import {SubscriptionUpgradeType} from '~/enums/SubscriptionUpgradeType';
import {useSubscriptionUpgrades} from '~/hooks/useSubscriptionUpgrades';
import {Liferay} from '~/services/liferay/liferay';

import SubscriptionUpgradeCards from './SubscriptionUpgradeCards';

vi.mock('~/context/ProjectContext', () => ({
	useProject: vi.fn(),
}));

vi.mock('~/hooks/useSubscriptionUpgrades', () => ({
	useSubscriptionUpgrades: vi.fn(),
}));

function mockSubscriptionUpgrades(data?: unknown[]) {
	vi.mocked(useSubscriptionUpgrades).mockReturnValue({
		data,
	} as unknown as ReturnType<typeof useSubscriptionUpgrades>);
}

describe('SubscriptionUpgradeCards', () => {
	beforeEach(() => {
		Liferay.CommerceContext.account = {
			accountId: 7,
			accountName: 'El Torero Spa',
		};
		Liferay.Util.navigate = vi.fn();

		vi.mocked(useProject).mockReturnValue({
			projectId: 'PRJCT-1',
		} as unknown as ReturnType<typeof useProject>);

		mockSubscriptionUpgrades([
			{
				contractEndDate: '2027-06-25',
				productExternalReferenceCode: 'PRDCT-DXP',
				targetProductId: 42,
				type: SubscriptionUpgradeType.CMP_ADD_ON,
			},
		]);
	});

	afterEach(() => {
		vi.clearAllMocks();
	});

	it('renders the CMP card on the product the add-on is eligible for', () => {
		render(
			<SubscriptionUpgradeCards productExternalReferenceCode="PRDCT-DXP" />
		);

		expect(
			screen.getByText('Content Marketing Platform')
		).toBeInTheDocument();
		expect(useSubscriptionUpgrades).toHaveBeenCalledWith(7, 'PRJCT-1');
	});

	it('opens the upgrade flow of the project when the CTA is clicked', async () => {
		render(
			<SubscriptionUpgradeCards productExternalReferenceCode="PRDCT-DXP" />
		);

		await userEvent.click(
			screen.getByRole('button', {name: 'Upgrade Now'})
		);

		expect(Liferay.Util.navigate).toHaveBeenCalledWith(
			expect.stringContaining(
				'/product-purchase?productId=42&projectExternalReferenceCode=PRJCT-1&upgradeType=cmp-add-on#/'
			)
		);
	});

	it('renders no card on another product', () => {
		render(
			<SubscriptionUpgradeCards productExternalReferenceCode="PRDCT-AI-HUB" />
		);

		expect(
			screen.queryByText('Content Marketing Platform')
		).not.toBeInTheDocument();
	});

	it('renders no card when the backend returns no eligible upgrade', () => {
		mockSubscriptionUpgrades([]);

		render(
			<SubscriptionUpgradeCards productExternalReferenceCode="PRDCT-DXP" />
		);

		expect(
			screen.queryByText('Content Marketing Platform')
		).not.toBeInTheDocument();
	});

	it('renders no card while the eligibility is unknown', () => {
		mockSubscriptionUpgrades(undefined);

		render(
			<SubscriptionUpgradeCards productExternalReferenceCode="PRDCT-DXP" />
		);

		expect(
			screen.queryByText('Content Marketing Platform')
		).not.toBeInTheDocument();
	});
});
