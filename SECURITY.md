# Security policy

Essage reads and sends your text messages, including one-time codes, so security problems matter a lot
here.

## Reporting a vulnerability

Please **do not open a public issue.** Report it privately through GitHub instead: open the
repository's **Security** tab and choose **Report a vulnerability**.

Include what an attacker could do, the steps to reproduce it, and the Essage and Android versions you
tested. You'll get a reply within a week. Once a fix is released, the report is credited to you unless
you'd rather stay anonymous.

## Scope

Examples of what counts:

- another app on the phone reading messages, codes or Essage's database through Essage;
- a crafted SMS or MMS that crashes Essage, runs code, or hides or forges messages;
- one-time codes leaking: to the clipboard after it should be cleared, onto the lock screen when
  hidden, or into notifications;
- App lock being bypassed;
- link previews reaching the network for texts they should skip;
- Essage using a list of business names that wasn't signed with its key, or treating a listed business as
  a saved contact.

Problems in Android itself or in your carrier's network are out of scope, but tell us anyway if
Essage could protect against them.

## Supported versions

Only the latest release gets security fixes.
