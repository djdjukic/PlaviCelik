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

        // Set up card reader info link button
        binding.buttonReaderLink.setOnClickListener(v -> {
            String url = getString(R.string.reader_info_url);
            android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_VIEW);
            intent.setData(android.net.Uri.parse(url));
            startActivity(intent);
        });
    }

    public void setShowTechnicalDetails(boolean show) {
        showTechnicalDetails = show;
        updateTechnicalDetailsVisibility();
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
//            Snackbar.make(binding.getRoot(), R.string.status_reader_connected, Snackbar.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onReaderDisconnected() {
        if (binding != null) {
            binding.textViewStatus.setText(R.string.status_waiting_reader);
            binding.cardReaderInfo.setVisibility(View.VISIBLE);
            hideAllCards();
            binding.imageViewPhoto.setVisibility(View.GONE);
            binding.imageViewPhoto.setImageBitmap(null);
            Snackbar.make(binding.getRoot(), R.string.status_reader_disconnected, Snackbar.LENGTH_LONG).show();
        }
    }

    @Override
    public void onCardInserted() {
        if (binding != null) {
            binding.textViewStatus.setText(R.string.status_card_inserted);
//            Snackbar.make(binding.getRoot(), R.string.status_card_inserted, Snackbar.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onCardRemoved() {
        if (binding != null) {
            binding.textViewStatus.setText(R.string.status_insert_card);
            hideAllCards();
            binding.imageViewPhoto.setVisibility(View.GONE);
            binding.imageViewPhoto.setImageBitmap(null);
            Snackbar.make(binding.getRoot(), R.string.status_card_removed, Snackbar.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onAtrRead(String atr) {
        if (binding != null) {
            binding.textViewStatus.setText(R.string.status_atr_success);
            binding.textViewAtr.setText("ATR: " + formatAtr(atr));
            // Apply visibility based on menu checkbox state
            updateTechnicalDetailsVisibility();
        }
    }

    @Override
    public void onEidDataRead(SerbianEidCard.EidInfo eidInfo) {
        if (binding != null && eidInfo != null) {
            binding.textViewStatus.setText(R.string.success_eid_read);

            // Display photo if available
            if (eidInfo.photo != null) {
                binding.imageViewPhoto.setImageBitmap(eidInfo.photo);
                binding.imageViewPhoto.setVisibility(View.VISIBLE);
            } else {
                binding.imageViewPhoto.setVisibility(View.GONE);
            }

            // Format and display document data
            String docText = getString(R.string.field_document_no) + " " + eidInfo.documentRegNo + "\n" +
                    getString(R.string.field_issued) + " " + formatDate(eidInfo.issuingDate) + "\n" +
                    getString(R.string.field_expires) + " " + formatDate(eidInfo.expiryDate) + "\n" +
                    getString(R.string.field_issuing_authority) + " " + eidInfo.issuingAuthority;
            binding.textViewDocument.setText(docText);
            binding.cardDocument.setVisibility(View.VISIBLE);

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
                if (eidInfo.communityOfBirth != null && !eidInfo.communityOfBirth.isEmpty()) {
                    personalText.append(", ").append(eidInfo.communityOfBirth);
                }
                if (eidInfo.stateOfBirth != null && !eidInfo.stateOfBirth.isEmpty()) {
                    personalText.append(", ").append(eidInfo.stateOfBirth);
                }
            }
            binding.textViewPersonal.setText(personalText.toString());
            binding.cardPersonal.setVisibility(View.VISIBLE);

            // Format and display residence data
            StringBuilder residenceText = new StringBuilder();
            if (eidInfo.street != null && !eidInfo.street.isEmpty()) {
                residenceText.append(eidInfo.street).append(" ").append(eidInfo.houseNumber);
                if (eidInfo.houseLetter != null && !eidInfo.houseLetter.isEmpty()) {
                    residenceText.append(eidInfo.houseLetter);
                }
                residenceText.append("\n");

                if (eidInfo.entrance != null && !eidInfo.entrance.isEmpty()) {
                    residenceText.append(getString(R.string.field_entrance)).append(" ").append(eidInfo.entrance).append(" ");
                }
                if (eidInfo.floor != null && !eidInfo.floor.isEmpty()) {
                    residenceText.append(getString(R.string.field_floor)).append(" ").append(eidInfo.floor).append(" ");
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
            residenceText.append(eidInfo.place).append(", ").append(eidInfo.community).append("\n");
            residenceText.append(eidInfo.state);
            if (eidInfo.addressDate != null && !eidInfo.addressDate.isEmpty()) {
                // Check if date is the invalid default value 01.01.0001
                if (eidInfo.addressDate.equals("01010001")) {
                    residenceText.append("\n\n").append(getString(R.string.field_address_date)).append(" ").append(getString(R.string.address_date_unavailable));
                } else {
                    residenceText.append("\n\n").append(getString(R.string.field_address_date)).append(" ").append(formatDate(eidInfo.addressDate));
                }
            }
            binding.textViewResidence.setText(residenceText.toString());
            binding.cardResidence.setVisibility(View.VISIBLE);

            // Success message already shown in status text - no need for Snackbar
        }
    }

    @Override
    public void onError(String message) {
        if (binding != null) {
            binding.textViewStatus.setText(message);
            Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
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

