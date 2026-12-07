Questions and answers the assistant uses. To add one: write `## ` and the question, and the answer under it.

## Who are the users of the product, and what can each of them do?
There are five kinds of users. Partners are the hosting partner responsible for deploying and managing the product instance and onboarding Accounts. Account and Service Admins are the team responsible for managing account and service configurations — this is who sets up templates, workflows, and roles for their Account. Service Providers are the team responsible for delivering services and improving the process, i.e. the department staff who review and act on applications. Citizens are the people seeking the service — applying for and tracking licenses, permits, and certificates. Ecosystem covers the parties responsible for verifying the validity of certificates, such as third parties scanning a QR code to confirm a certificate is genuine.

## What kinds of licenses, permits, and certificates are supported today?
Two templates are available today. Business License (also called Trade License, Business Registration, or Shop License) lets citizens apply for a general business operating license, with a configurable business category hierarchy and a full inspection-based approval workflow — currently for new issuance only, with renewal coming soon. Fire No Objection Certificate (Fire NOC) certifies that a building complies with fire safety requirements, with a configurable usage-type hierarchy and a fire-safety inspection workflow — currently for new applications only, with provisional and renewal flows coming soon. More templates can be added by your implementation partner via the Template Builder.

## Can the fields on an application form be customized per license or permit type?
Yes. In this version, form fields, validations, workflow steps, roles, and generated documents for a license, permit, or certificate template are configured through the Template Builder in the Admin Console, with no code changes required. Fees and notifications are configured on your behalf by your implementation partner today; self-serve UI control over fees and notifications is planned for the next release.

## Can the input form differ by sub-category within the same template (e.g. a different form per business category)?
Category-wise forms aren't supported today — a template has one form. What you can do instead is add dependent fields: specific fields that only appear and need to be filled in when a particular category value is selected.

## Is document verification automatic, or does a reviewing officer check documents manually?
Document verification is currently manual.

## Can an application be routed to multiple external departments (e.g. Fire, Health, Police) for clearance within one workflow?
Yes. We've seen two ways Accounts handle this: giving each department access to the same system so they can record their own approval directly, or a system-to-system integration where the workflow routes the action out to the department's system and the completion is recorded back.

## Can a template support both a permanent license and a short-validity or temporary one (e.g. an event-specific permit)?
Yes. Both temporary validity (a number of days declared by the applicant) and fixed validity (e.g. X months or X years) are supported today. A lifetime-validity use case will be available with release 1.1.

## Can departments set their own fees and payment rules per license type?
Yes. Payment logic — fee amounts, fee types, and payment gateway integration — is configured per template.

## Can fee computation differ by sub-category within the same template (e.g. by business category or usage type)?
Yes. A fee can be set up to depend on fields like category and sub-category, employee count, or area — the Fees configurator builds a rate for every combination of the categories you choose, and can layer slabs or a per-unit formula on top. So different business categories or usage types within the same template can each carry their own fee logic.

## Can I edit the list of documents citizens are required to submit with an application?
Yes. The required documents checklist for an application is configured per template through the Template Builder's Checklists section — no code change is needed to add, remove, or mark a document as mandatory.

## Is there a default SLA for each step in the workflow, and can it be changed?
Yes. Every workflow step carries an SLA that's set when the template's workflow is configured, so turnaround-time expectations are defined per license or permit type rather than fixed product-wide.

## Is an inspection step mandatory in the approval workflow?
Not as a fixed product rule. Workflow steps — including whether an inspection step is required — are configured by the admin while configuring a template or setting up a new service. Both templates available today, Business License and Fire NOC, happen to include an inspection step because that's how their workflows were configured, not because inspection is required by the product itself.

## Can citizens track the status of their application?
Yes. The citizen portal shows real-time application status as it moves through each workflow step, from submission to approval or rejection. Beyond tracking, citizens can also complete tasks online that would otherwise require an office visit — such as making payments and downloading their issued license or certificate.

## Can an applicant edit their application after submitting it?
Only if the department sends it back for correction. In that case the applicant can add comments and documents to address the correction. Otherwise, a submitted application cannot be edited.

## Are there built-in dashboards for tracking application volume, SLA compliance, or revenue?
Yes. Dashboards are available out of the box for every template. If an Account needs additional KPIs beyond the defaults, the account owner can contact their implementation partner to have them added.

## Can citizens apply through a mobile app?
There's no dedicated native mobile app — citizens apply through a mobile-responsive web interface, so the same citizen portal works whether they're on a phone, tablet, or desktop.

## Does the product work offline, for example for an inspector doing a site visit?
Not currently. Offline support for the web apps is not available today — an internet connection is required to use the product.

## Is this a multi-tenant product, or does each department need its own installation?
It's a single SaaS product shared across Accounts. Each Account (e.g. a municipal corporation or department) gets its own isolated configuration, templates, users, and data — no separate installation needed. A single Account can also go live with multiple license, permit, or certificate types at once.

## I have a license or permit use case that isn't in the template list — can it be created?
Yes. Your implementation partner can build a new template for your use case using the product's APIs, so you're never limited to the templates listed today. And we're going further — an upcoming release will put that same template-creation power directly in your hands, so you can stand up a new license or permit type yourself without waiting on a partner.

## I already have a database of existing licenses — can I upload it into the system?
Yes, your implementation partner can migrate an existing database into the system. That said, we recommend starting fresh and having citizens file directly on the product going forward. Every record created this way is transaction data captured by the system itself, giving it a much higher degree of trust than a bulk-migrated record whose original provenance can't be verified.

## Can government staff or roles be bulk-onboarded?
Not currently. User creation is one by one only.

## Can citizens or third parties verify that a license or certificate is genuine?
Yes. Every issued license, permit, or certificate carries a QR code that can be scanned to verify its authenticity and current status. This is verified using a trusted Verifiable Credentials service — the product comes out of the box with Walt, but partners can integrate with their preferred VC provider instead.

## Does the product integrate with external systems beyond payment, SMS, and email gateways?
Yes. Beyond payment, SMS, and email gateway integration, the product also supports integration for verifiable credentials.

## How long does it take to go live with a new Account and start taking applications?
Based on this release: a partner can onboard a new Account in under 30 minutes, create a new template for a use case in under a day, and an admin can configure that template with minimal partner support in under a day — after which citizens can apply for a certificate in under 10 minutes. Release 1.1 speeds this up further, with a partner able to create a new template in under 4 hours.

## How do I change the language of the app?
Use the language button at the top right of the page.

## How do I add a new service? Where are the templates?
On the Dashboard choose Add service. Templates in the side menu shows Choose a service template, with ready-made templates to start from.

## How do I change a service's setup? What are the setup tabs?
On the Dashboard choose Modify on the service. The tabs are Template Setup, Categories, Forms, Process Flow, Documents, Collection, Fee Payment and Notifications. Complete Setup is at the top right.

## What does Manage show on a service? Where is the deployment history?
Manage on a service shows its Deployment History: each time it went live or was republished, which version, by whom, and whether it succeeded.

## How do I add steps and actions to the workflow? How do I set up fees and try them?
In Modify, the Process Flow tab has Add State and Add Action. The Fee Payment tab has Add Fee Component, and Try saved fees to test them. The Collection tab sets where fees are collected, the payment modes and the bill expiry.

## Where do I add staff users and manage roles, boundaries, branding and languages?
The side menu has Organization Profile, Users & Access, Manage Boundaries, Branding & Theme, and languages. Users & Access has Create Users, and tabs for Users and Roles & Permissions.
