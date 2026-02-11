package com.mmcentar.plavicelik;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;

import com.google.android.material.snackbar.Snackbar;
import com.mmcentar.plavicelik.databinding.FragmentFirstBinding;

public class FirstFragment extends Fragment implements MainActivity.CardStatusListener {

    private FragmentFirstBinding binding;
    private MainActivity mainActivity;
    private boolean showTechnicalDetails = false; // Track menu checkbox state

    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater, ViewGroup container,
            Bundle savedInstanceState
    ) {
        binding = FragmentFirstBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        // Register as listener with MainActivity
        if (getActivity() instanceof MainActivity) {
            mainActivity = (MainActivity) getActivity();
            mainActivity.setCardStatusListener(this);
        }

        // Set up FAB click listener
        binding.fab.setOnClickListener(v -> {
            if (mainActivity != null) {
                mainActivity.exportPdf();
            }
        });
        // FAB is initially disabled until card is read
        binding.fab.setEnabled(false);

        // Set up Exit Test Mode FAB click listener
        binding.fabExitTestMode.setOnClickListener(v -> {
            if (mainActivity != null) {
                mainActivity.exitTestMode();
            }
        });

        // Handle window insets for FAB positioning (since we don't use fitsSystemWindows)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, windowInsets) -> {
            androidx.core.graphics.Insets insets = windowInsets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars());

            int marginDp16 = (int) (16 * getResources().getDisplayMetrics().density);

            // Update main FAB bottom margin to account for navigation bar
            android.view.ViewGroup.MarginLayoutParams fabParams =
                (android.view.ViewGroup.MarginLayoutParams) binding.fab.getLayoutParams();
            fabParams.bottomMargin = insets.bottom + marginDp16;
            fabParams.rightMargin = insets.right + marginDp16;
            binding.fab.setLayoutParams(fabParams);

            // Update Exit Test Mode FAB bottom margin to account for navigation bar
            android.view.ViewGroup.MarginLayoutParams exitFabParams =
                (android.view.ViewGroup.MarginLayoutParams) binding.fabExitTestMode.getLayoutParams();
            exitFabParams.bottomMargin = insets.bottom + marginDp16;
            exitFabParams.leftMargin = insets.left + marginDp16;
            binding.fabExitTestMode.setLayoutParams(exitFabParams);

            // Apply padding to ScrollView after FAB has been laid out and measured
            // This ensures we get the correct FAB height for bottom padding calculation
            binding.fab.post(() -> {
                if (binding != null) {
                    int fabHeight = binding.fab.getHeight();

                    // Apply padding to ScrollView to prevent content from going under navigation bar
                    // This is especially important in landscape mode where nav bar can be on the side
                    binding.scrollView.setPadding(
                        insets.left,  // Left padding for nav bar in landscape (left side)
                        binding.scrollView.getPaddingTop(),  // Keep existing top padding
                        insets.right, // Right padding for nav bar in landscape (right side)
                        insets.bottom + fabHeight + marginDp16 // Add extra space for FAB + margin
                    );
                }
            });

            return windowInsets;
        });


        // Set up card reader info link button
        binding.buttonReaderLink.setOnClickListener(v -> {
            String url = getString(R.string.reader_info_url);
            android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_VIEW);
            intent.setData(android.net.Uri.parse(url));
            startActivity(intent);
        });

        // Set up test mode button
        binding.buttonTestMode.setOnClickListener(v -> {
            if (mainActivity != null) {
                mainActivity.enterTestMode();
            }
        });
    }

    public void setShowTechnicalDetails(boolean show) {
        showTechnicalDetails = show;
        updateTechnicalDetailsVisibility();
    }

    public void showReaderInfo() {
        if (binding != null) {
            binding.cardReaderInfo.setVisibility(View.VISIBLE);
            // Slide in from top
            binding.cardReaderInfo.setTranslationY(-binding.cardReaderInfo.getHeight());
            binding.cardReaderInfo.animate()
                .translationY(0)
                .setDuration(200)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .start();
        }
    }

    public void hideReaderInfo() {
        if (binding != null && binding.cardReaderInfo.getVisibility() == View.VISIBLE) {
            // Slide out to top
            binding.cardReaderInfo.animate()
                .translationY(-binding.cardReaderInfo.getHeight())
                .setDuration(200)
                .setInterpolator(new android.view.animation.AccelerateInterpolator())
                .withEndAction(() -> {
                    if (binding != null) {
                        binding.cardReaderInfo.setVisibility(View.GONE);
                    }
                })
                .start();
        }
    }

    public void showExitTestModeFab() {
        if (binding != null) {
            binding.fabExitTestMode.setVisibility(View.VISIBLE);
        }
    }

    public void hideExitTestModeFab() {
        if (binding != null) {
            binding.fabExitTestMode.setVisibility(View.GONE);
        }
    }

    private void updateTechnicalDetailsVisibility() {
        if (binding != null) {
            // Only show if checkbox is enabled AND we have ATR data (not default "No ATR data")
            String atrText = binding.textViewAtr.getText().toString();
            boolean hasAtrData = !atrText.equals(getString(R.string.atr_none));

            if (showTechnicalDetails && hasAtrData) {
                binding.cardSettings.setVisibility(View.VISIBLE);
            } else {
                binding.cardSettings.setVisibility(View.GONE);
            }
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();

        // Unregister listener
        if (mainActivity != null) {
            mainActivity.setCardStatusListener(null);
        }

        binding = null;
    }

    @Override
    public void onReaderConnected() {
        if (binding != null) {
            binding.textViewStatus.setText(R.string.status_reader_connected);
            binding.cardReaderInfo.setVisibility(View.GONE);

            // Clear any test mode data that might be displayed
            binding.fab.setEnabled(false);
            hideAllCards();
            binding.imageViewPhoto.setVisibility(View.GONE);
            binding.imageViewPhoto.setImageBitmap(null);
            binding.cardSettings.setVisibility(View.GONE);
            binding.textViewAtr.setText(R.string.atr_none);
        }
    }

    @Override
    public void onReaderDisconnected() {
        if (binding != null) {
            binding.textViewStatus.setText(R.string.status_waiting_reader);
            binding.fab.setEnabled(false);
            hideAllCards();
            binding.imageViewPhoto.setVisibility(View.GONE);
            binding.imageViewPhoto.setImageBitmap(null);

            // Show card reader info with slide-in animation
            showReaderInfo();

            // Anchor snackbar to main FAB
            Snackbar snackbar = Snackbar.make(binding.getRoot(), R.string.status_reader_disconnected, Snackbar.LENGTH_LONG);
            snackbar.setAnchorView(binding.fab);
            snackbar.show();
        }
    }

    @Override
    public void onCardInserted() {
        if (binding != null) {
            binding.textViewStatus.setText(R.string.status_card_inserted);
        }
    }

    @Override
    public void onCardRemoved() {
        if (binding != null) {
            binding.textViewStatus.setText(R.string.status_insert_card);
            binding.fab.setEnabled(false);

            // Animate cards out with reverse staggered timing (document first, personal last)
            animateCardOut(binding.cardDocument, 0);
            animateCardOut(binding.cardResidence, 0);
            animateCardOut(binding.cardPersonal, 0);

            // Hide photo after animation completes
            binding.getRoot().postDelayed(() -> {
                if (binding != null) {
                    binding.imageViewPhoto.setVisibility(View.GONE);
                    binding.imageViewPhoto.setImageBitmap(null);
                    binding.cardSettings.setVisibility(View.GONE);
                    binding.textViewAtr.setText(R.string.atr_none);
                }
            }, 500);  // Wait for all animations to complete
        }
    }

    @Override
    public void onAtrRead(String atr) {
        if (binding != null) {
            if (!mainActivity.isInTestMode())
                binding.textViewStatus.setText(R.string.status_atr_success);
            binding.textViewAtr.setText(getString(R.string.atr_format, formatAtr(atr)));
            // Apply visibility based on menu checkbox state
            updateTechnicalDetailsVisibility();
        }
    }

    @Override
    public void onEidDataRead(SerbianEidCard.EidInfo eidInfo) {
        if (binding != null && eidInfo != null) {
            if (!mainActivity.isInTestMode())
                binding.textViewStatus.setText(R.string.success_eid_read);

            // Enable FAB now that we have eID data
            binding.fab.setEnabled(true);

            // Display photo if available
            if (eidInfo.photo != null) {
                binding.imageViewPhoto.setImageBitmap(eidInfo.photo);
                binding.imageViewPhoto.setVisibility(View.VISIBLE);
            } else {
                binding.imageViewPhoto.setVisibility(View.GONE);
            }

            // Format and display personal data
            StringBuilder personalText = new StringBuilder();

            // Surname (Last Name)
            personalText.append(getString(R.string.field_surname)).append(" ").append(eidInfo.surname).append("\n");

            // Given Name (First Name)
            personalText.append(getString(R.string.field_given_name)).append(" ").append(eidInfo.givenName).append("\n");

            // Parent's Name (Middle Name)
            if (eidInfo.parentGivenName != null && !eidInfo.parentGivenName.isEmpty()) {
                personalText.append(getString(R.string.field_parent_name)).append(" ").append(eidInfo.parentGivenName).append("\n");
            }

            personalText.append("\n");
            personalText.append(getString(R.string.field_personal_number)).append(" ").append(eidInfo.personalNumber).append("\n");
            personalText.append(getString(R.string.field_sex)).append(" ").append(eidInfo.sex).append("\n");
            personalText.append(getString(R.string.field_date_of_birth)).append(" ").append(formatDate(eidInfo.dateOfBirth)).append("\n");
            if (eidInfo.placeOfBirth != null && !eidInfo.placeOfBirth.isEmpty()) {
                personalText.append(getString(R.string.field_place_of_birth)).append(" ").append(eidInfo.placeOfBirth);
                if (eidInfo.municipalityOfBirth != null && !eidInfo.municipalityOfBirth.isEmpty()) {
                    personalText.append(", ").append(eidInfo.municipalityOfBirth);
                }
                if (eidInfo.stateOfBirth != null && !eidInfo.stateOfBirth.isEmpty()) {
                    personalText.append(", ").append(eidInfo.stateOfBirth);
                }
            }
            binding.textViewPersonal.setText(personalText.toString());

            // Format and display residence data
            StringBuilder residenceText = new StringBuilder();
            if (eidInfo.street != null && !eidInfo.street.isEmpty()) {
                residenceText.append(getString(R.string.field_street_no)).append(" ");
                residenceText.append(eidInfo.street).append(" ").append(eidInfo.houseNumber);
                if (eidInfo.houseLetter != null && !eidInfo.houseLetter.isEmpty()) {
                    residenceText.append(eidInfo.houseLetter);
                }
                residenceText.append("\n");

                if (eidInfo.entrance != null && !eidInfo.entrance.isEmpty()) {
                    residenceText.append(getString(R.string.field_entrance)).append(" ").append(eidInfo.entrance);
                    if (eidInfo.floor != null && !eidInfo.floor.isEmpty() || eidInfo.apartmentNumber != null && !eidInfo.apartmentNumber.isEmpty()) {
                        residenceText.append(", ");
                    }
                }
                if (eidInfo.floor != null && !eidInfo.floor.isEmpty()) {
                    residenceText.append(getString(R.string.field_floor)).append(" ").append(eidInfo.floor);
                    if (eidInfo.apartmentNumber != null && !eidInfo.apartmentNumber.isEmpty()) {
                        residenceText.append(", ");
                    }
                }
                if (eidInfo.apartmentNumber != null && !eidInfo.apartmentNumber.isEmpty()) {
                    residenceText.append(getString(R.string.field_apartment)).append(" ").append(eidInfo.apartmentNumber);
                }
                if (residenceText.toString().contains(getString(R.string.field_entrance)) ||
                    residenceText.toString().contains(getString(R.string.field_floor)) ||
                    residenceText.toString().contains(getString(R.string.field_apartment))) {
                    residenceText.append("\n");
                }
            }
            residenceText.append(getString(R.string.field_place)).append(" ").append(eidInfo.place).append("\n");
            residenceText.append(getString(R.string.field_municipality)).append(" ").append(eidInfo.municipality).append("\n");
            residenceText.append(getString(R.string.field_state)).append(" ").append(eidInfo.state);
            if (eidInfo.addressDate != null && !eidInfo.addressDate.isEmpty()) {
                // Check if date is the invalid default value 01.01.0001
                if (eidInfo.addressDate.equals("01010001")) {
                    residenceText.append("\n\n").append(getString(R.string.field_address_date)).append(" ").append(getString(R.string.address_date_unavailable));
                } else {
                    residenceText.append("\n\n").append(getString(R.string.field_address_date)).append(" ").append(formatDate(eidInfo.addressDate));
                }
            }
            binding.textViewResidence.setText(residenceText.toString());

            // Format and display document data
            String docText = getString(R.string.field_document_no) + " " + eidInfo.documentRegNo + "\n" +
                    getString(R.string.field_issued) + " " + formatDate(eidInfo.issuingDate) + "\n" +
                    getString(R.string.field_expires) + " " + formatDate(eidInfo.expiryDate) + "\n" +
                    getString(R.string.field_issuing_authority) + " " + eidInfo.issuingAuthority;
            binding.textViewDocument.setText(docText);

            // Check if card reader info is visible and animating out
            // If so, delay card animations until after it's hidden
            long baseDelay = 0;
            if (binding.cardReaderInfo.getVisibility() == View.VISIBLE) {
                // Card reader info is sliding out (200ms animation)
                // Add extra delay to wait for it to finish and layout to reflow
                baseDelay = 250; // 200ms animation + 50ms buffer for layout reflow
            }

            // Scroll to top first so user sees the content area where cards will appear
            binding.scrollView.scrollTo(0, 0);

            // Show cards with staggered slide-in animation after scrolling
            animateCardIn(binding.cardPersonal, baseDelay);
            animateCardIn(binding.cardResidence, baseDelay);
            animateCardIn(binding.cardDocument, baseDelay);
        }
    }

    /**
     * Animate a card sliding in from bottom with a delay
     */
    private void animateCardIn(View card, long delayMillis) {
        card.setVisibility(View.VISIBLE);
        android.view.animation.Animation slideIn = android.view.animation.AnimationUtils.loadAnimation(
            requireContext(), R.anim.slide_in_bottom);
        slideIn.setStartOffset(delayMillis);
        card.startAnimation(slideIn);
    }

    /**
     * Animate a card sliding out to bottom with a delay
     */
    private void animateCardOut(View card, long delayMillis) {
        if (card.getVisibility() != View.VISIBLE) {
            return;  // Don't animate if already hidden
        }

        android.view.animation.Animation slideOut = android.view.animation.AnimationUtils.loadAnimation(
            requireContext(), R.anim.slide_out_bottom);
        slideOut.setStartOffset(delayMillis);
        slideOut.setAnimationListener(new android.view.animation.Animation.AnimationListener() {
            @Override
            public void onAnimationStart(android.view.animation.Animation animation) {}

            @Override
            public void onAnimationEnd(android.view.animation.Animation animation) {
                card.setVisibility(View.GONE);
            }

            @Override
            public void onAnimationRepeat(android.view.animation.Animation animation) {}
        });
        card.startAnimation(slideOut);
    }

    @Override
    public void onError(String message) {
        if (binding != null) {
            binding.textViewStatus.setText(message);
            Snackbar snackbar = Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG);
            snackbar.setAnchorView(binding.fab);
            snackbar.show();
        }
    }

    @Override
    public void onStatusChanged(String status) {
        if (binding != null) {
            binding.textViewStatus.setText(status);
        }
    }

    private void hideAllCards() {
        binding.cardDocument.setVisibility(View.GONE);
        binding.cardPersonal.setVisibility(View.GONE);
        binding.cardResidence.setVisibility(View.GONE);
        binding.cardSettings.setVisibility(View.GONE);
        binding.textViewAtr.setText(R.string.atr_none);
    }

    private String formatAtr(String atr) {
        if (atr == null || atr.isEmpty()) {
            return getString(R.string.atr_none);
        }
        return atr;
    }

    private String formatDate(String date) {
        if (date == null || date.length() != 8) {
            return date;
        }

        // Convert DDMMYYYY to DD.MM.YYYY
        return date.substring(0, 2) + "." + date.substring(2, 4) + "." + date.substring(4, 8);
    }
}

